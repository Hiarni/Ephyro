package org.jellyfin.androidtv.ui.playback

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.repository.ExternalAppRepository
import org.jellyfin.androidtv.di.defaultDeviceInfo
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.marksWatched
import org.jellyfin.androidtv.ui.playback.external.ExternalPlayData
import org.jellyfin.androidtv.ui.playback.external.ExternalPlayItem
import org.jellyfin.androidtv.ui.playback.external.ExternalPlayResult
import org.jellyfin.androidtv.ui.playback.external.apiOfAccount
import org.jellyfin.androidtv.ui.playback.rewrite.onStopReported
import org.jellyfin.androidtv.util.componentName
import org.jellyfin.androidtv.util.sdk.getDisplayName
import org.jellyfin.playback.jellyfin.playsession.LostStops
import org.jellyfin.playback.jellyfin.playsession.mayPass
import org.jellyfin.playback.jellyfin.playsession.withdrawWatchedMark
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.client.extensions.subtitleApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import org.jellyfin.sdk.model.extensions.inWholeTicks
import org.jellyfin.sdk.model.extensions.ticks
import org.jellyfin.sdk.model.serializer.toUUID
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import org.koin.android.ext.android.inject
import timber.log.Timber
import java.io.File
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Activity that, once opened, opens the first item of the [VideoQueueManager.getCurrentVideoQueue] list in an external media player app.
 * Once returned it will notify the server of item completion.
 */
class ExternalPlayerActivity : ComponentActivity() {
	companion object {
		const val EXTRA_POSITION = "position"

		/** The player for this start, also for what follows in the queue. Without it the one of the settings. */
		const val EXTRA_PLAYER = "player"
		private const val STATE_STARTED = "started"
	}

	private val videoQueueManager by inject<VideoQueueManager>()
	private val dataRefreshService by inject<DataRefreshService>()
	private val externalAppRepository by inject<ExternalAppRepository>()
	private val api by inject<ApiClient>()
	private val sessionRepository by inject<SessionRepository>()
	private val authenticationStore by inject<AuthenticationStore>()
	private val jellyfin by inject<Jellyfin>()
	private val deviceInfo by inject<DeviceInfo>(defaultDeviceInfo)
	private val openVideoPlayers by inject<OpenVideoPlayers>()
	private val userPreferences by inject<UserPreferences>()
	private val lostStops by inject<LostStops>()

	private val playVideoLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
		Timber.i("Playback finished with result code ${result.resultCode}")

		val item = startedItem
		startedItem = null
		val player = item?.player()?.let(externalAppRepository::getExternalPlayerApi) ?: externalAppRepository.defaultExternalPlayerApi

		lifecycleScope.launch {
			when (val playResult = player.parseResult(result)) {
				is ExternalPlayResult.Success -> onPlayResultSuccess(item, playResult)
				is ExternalPlayResult.Failed -> onPlayResultFailed()
			}
		}
	}

	/** What the external player was started with and has not reported back yet. */
	private var startedItem: ExternalPlayItem? = null
		set(value) {
			field = value
			if (value != null) account = value.serverId to value.userId
		}

	/** Who started this: it stays for the next episodes, even when the session ends while the other app is open. */
	private var account: Pair<String?, String?>? = null

	private fun ExternalPlayItem.player(): ActivityInfo? = try {
		ComponentName.unflattenFromString(component)?.let { packageManager.getActivityInfo(it, 0) }
	} catch (_: PackageManager.NameNotFoundException) {
		null
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		openVideoPlayers.external = true

		if (savedInstanceState == null) {
			playNext(intent.getLongExtra(EXTRA_POSITION, 0).milliseconds)
			return
		}

		// Made anew while the external player is open: its result is still to come, starting it again would lose that
		startedItem = savedInstanceState.getString(STATE_STARTED)?.let { Json.decodeFromString<ExternalPlayItem>(it) }
		if (startedItem == null) finish()
	}

	override fun onDestroy() {
		super.onDestroy()
		openVideoPlayers.external = false
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		startedItem?.let { outState.putString(STATE_STARTED, Json.encodeToString(it)) }
	}

	private fun playNext(position: Duration = Duration.ZERO) {
		val currentPosition = videoQueueManager.getCurrentMediaPosition()
		val item = videoQueueManager.getCurrentVideoQueue().getOrNull(currentPosition) ?: return finish()
		val mediaSource = item.mediaSources?.firstOrNull { it.id?.toUUIDOrNull() == item.id }

		if (mediaSource == null) {
			Toast.makeText(this, R.string.msg_no_playable_items, Toast.LENGTH_LONG).show()
			finish()
		} else {
			playItem(item, mediaSource, position)
		}
	}

	private fun playItem(item: BaseItemDto, mediaSource: MediaSourceInfo, position: Duration) {
		val videoUrl = api.videosApi.getVideoStreamUrl(
			itemId = item.id,
			mediaSourceId = mediaSource.id,
			static = true,
		).toUri()

		val playIntent = Intent(Intent.ACTION_VIEW).apply {
			val mediaType = when (item.mediaType) {
				MediaType.VIDEO -> "video/*"
				MediaType.AUDIO -> "audio/*"
				else -> null
			}

			// Set configured app to launch
			val chosen = this@ExternalPlayerActivity.intent.getStringExtra(EXTRA_PLAYER)?.let(ComponentName::unflattenFromString)
			(chosen ?: externalAppRepository.getCurrentExternalPlayerApp(this@ExternalPlayerActivity)?.componentName)
				?.let(::setComponent)

			setDataAndTypeAndNormalize(videoUrl, mediaType)
		}

		val resolveInfo = packageManager.queryIntentActivities(playIntent, 0).firstOrNull()
		if (resolveInfo == null) {
			Toast.makeText(this, R.string.no_player_message, Toast.LENGTH_LONG).show()
			finish()
			return
		}

		// Find player implementation to use
		val player = externalAppRepository.getExternalPlayerApi(resolveInfo.activityInfo)

		// Create play data and assign
		val playData = ExternalPlayData(
			url = videoUrl,
			title = item.getDisplayName(this),
			fileName = mediaSource.path?.let { File(it).name },
			externalSubtitles = mediaSource.mediaStreams
				?.filter { it.type == MediaStreamType.SUBTITLE && it.isExternal }
				?.sortedWith(compareByDescending<MediaStream> { it.isDefault }.thenBy { it.index })
				.orEmpty()
				.map { mediaStream ->
					// We cannot use the DeliveryUrl as that is only populated when using the playback info API, which we skip as we'll
					// always direct play when using external players. We need to infer the subtitle format based on its path (similar to
					// how the server calculates it)
					val format = mediaStream.path?.substringAfterLast('.', missingDelimiterValue = mediaStream.codec.orEmpty()) ?: "srt"
					val url = api.subtitleApi.getSubtitleUrl(
						routeItemId = item.id,
						routeMediaSourceId = mediaSource.id.toString(),
						routeIndex = mediaStream.index,
						routeFormat = format,
					).toUri()

					ExternalPlayData.Subtitle(
						mediaStream = mediaStream,
						url = url,
						name = mediaStream.displayTitle ?: mediaStream.title,
						language = mediaStream.language
					)
				},
			position = position,
		)
		player.populateIntent(playIntent, playData)

		Timber.i("Starting item ${item.id} from $position using $player. playData=$playData")

		// Launch playback
		try {
			val session = sessionRepository.currentSession.value
			val (serverId, userId) = account?.takeIf { it.first != null } ?: (session?.serverId?.toString() to session?.userId?.toString())
			startedItem = ExternalPlayItem(
				id = item.id.toString(),
				mediaSourceId = mediaSource.id,
				type = item.type,
				runTimeTicks = mediaSource.runTimeTicks ?: item.runTimeTicks,
				component = resolveInfo.activityInfo.componentName.flattenToString(),
				serverId = serverId,
				userId = userId,
				startedAt = SystemClock.elapsedRealtime(),
				startTicks = position.inWholeTicks,
				played = item.userData?.played == true,
			)
			lostStops.forget(api.accessToken, item.id)
			playVideoLauncher.launch(playIntent)
		} catch (_: ActivityNotFoundException) {
			Toast.makeText(this, R.string.no_player_message, Toast.LENGTH_LONG).show()
			finish()
		}
	}

	private fun onPlayResultFailed() {
		Toast.makeText(this, R.string.video_error_unknown_error, Toast.LENGTH_LONG).show()
		finish()
	}

	private suspend fun onPlayResultSuccess(item: ExternalPlayItem?, playResult: ExternalPlayResult.Success) {
		val played = videoQueueManager.getCurrentVideoQueue().getOrNull(videoQueueManager.getCurrentMediaPosition())

		// Advance queue
		videoQueueManager.setCurrentMediaPosition(videoQueueManager.getCurrentMediaPosition() + 1)

		// Check cache if we have an item to report on
		if (item == null) {
			Toast.makeText(this@ExternalPlayerActivity, R.string.video_error_unknown_error, Toast.LENGTH_LONG).show()
			finish()
			return
		}

		val runtime = item.runTimeTicks?.ticks
		if (!item.isTold(playResult, now = SystemClock.elapsedRealtime())) return finish()

		// Determine end position for reporting
		val endPosition = when {
			// Use supplied position if set
			playResult.position != null -> playResult.position
			// Use runtime as fallback if completed
			playResult.completed == true -> runtime

			// Omit position if none is given and no completion signal is given
			else -> null
		}

		// Determine if the next queue item should be played
		val shouldPlayNext = when {
			playResult.completed != null -> playResult.completed
			runtime != null && endPosition != null -> endPosition >= (runtime * 0.9)
			else -> false
		}

		// Report playback event
		val watchedWith = api.accessToken
		val tell: suspend () -> Unit = {
			withContext(Dispatchers.IO) {
				val account = item.apiOfAccount(api, sessionRepository.currentSession.value, authenticationStore, jellyfin, deviceInfo)
				checkNotNull(account) { "The account that started this is gone" }
				account.playStateApi.reportPlaybackStopped(
					PlaybackStopInfo(
						itemId = item.id.toUUID(),
						mediaSourceId = item.mediaSourceId,
						positionTicks = endPosition?.inWholeTicks,
						failed = false,
					)
				)
				if (!item.played && !userPreferences.marksWatched(item.type)) {
					runCatching { account.withdrawWatchedMark(item.id.toUUID()) }
						.onFailure { error -> Timber.w(error, "Failed to withdraw the watched mark") }
				}
			}
			dataRefreshService.onStopReported(item.id.toUUID(), told = true)
		}
		// Without a position the server takes it for watched
		dataRefreshService.playbackEnded(item.id.toUUID(), endPosition ?: Duration.ZERO, episode = item.type == BaseItemKind.EPISODE)
		runCatching { tell() }.onFailure { error ->
			dataRefreshService.onStopReported(item.id.toUUID(), told = false)
			Timber.w(error, "Failed to report playback stop event")
			if (error.mayPass()) lostStops.retry(watchedWith, item.id.toUUID(), tell)
			Toast.makeText(this@ExternalPlayerActivity, R.string.video_error_unknown_error, Toast.LENGTH_LONG).show()
		}

		// Update data refresh service
		dataRefreshService.lastPlayback = Instant.now()
		// The details page goes along with the episodes
		if (played != null && played.id == item.id.toUUIDOrNull()) dataRefreshService.lastPlayedItem = played
		when (item.type) {
			BaseItemKind.MOVIE -> dataRefreshService.lastMoviePlayback = Instant.now()
			BaseItemKind.EPISODE -> dataRefreshService.lastTvPlayback = Instant.now()
			else -> Unit
		}

		// Act on
		if (shouldPlayNext) playNext()
		else finish()
	}
}
