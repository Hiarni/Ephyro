package org.jellyfin.androidtv.ui.itemhandling

import android.content.Context
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.playback.PlaybackLauncher
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import timber.log.Timber
import java.util.UUID

/** Opens or plays a clicked card, following [ItemLaunchRules]. */
class ItemLauncher(
	private val api: ApiClient,
	private val navigationRepository: NavigationRepository,
	private val mediaManager: MediaManager,
	private val playbackLauncher: PlaybackLauncher,
	private val playbackHelper: PlaybackHelper,
) {
	private var loading: Job? = null

	/**
	 * Opens or plays [rowItem], the card clicked in [launchContext]. What has to be loaded first is bound to [owner],
	 * the page as it is on show: leaving it (Back) cancels the load, so nothing starts afterwards.
	 */
	fun launch(rowItem: BaseRowItem, launchContext: LaunchContext, context: Context, owner: LifecycleOwner) {
		val item = rowItem.baseItem
		if (rowItem.baseRowType == BaseRowType.BaseItem && item != null) Timber.i("Item selected: %s (%s)", item.name, item.type)

		perform(ItemLaunchRules.decide(rowItem, launchContext, mediaManager.audioState()), context, owner)
	}

	@Suppress("CyclomaticComplexMethod")
	private fun perform(action: ItemLaunchAction, context: Context, screen: LifecycleOwner) {
		val cannotPlay = { Toast.makeText(context, R.string.msg_cannot_play_time, Toast.LENGTH_LONG).show() }
		when (action) {
			ItemLaunchAction.None -> Unit
			is ItemLaunchAction.UserView ->
				loadThen(screen, { ItemLauncherHelper.getUserViewDestination(action.item) }, then = navigationRepository::navigate)

			is ItemLaunchAction.Details -> navigationRepository.navigate(Destinations.itemDetails(action.itemId))
			is ItemLaunchAction.TrackList -> navigationRepository.navigate(Destinations.itemList(action.itemId))
			is ItemLaunchAction.FolderBrowser -> navigationRepository.navigate(Destinations.folderBrowser(action.item))
			is ItemLaunchAction.CollectionBrowser -> navigationRepository.navigate(Destinations.collectionBrowser(action.item))
			is ItemLaunchAction.LibraryBrowser -> navigationRepository.navigate(Destinations.libraryBrowser(action.item, null))
			is ItemLaunchAction.PhotoPlayer ->
				navigationRepository.navigate(Destinations.photoPlayer(action.itemId, false, action.sortBy, action.sortOrder))

			ItemLaunchAction.NowPlaying -> navigationRepository.navigate(Destinations.nowPlaying)
			is ItemLaunchAction.PlayFromQueue -> {
				Timber.d("playing audio queue item")
				mediaManager.playFrom(action.entry)
			}

			is ItemLaunchAction.PlayTrack -> playbackLauncher.launch(context, listOf(action.item))
			is ItemLaunchAction.PlayTracks -> {
				Timber.d("playing audio item")
				playbackLauncher.launch(context, action.items, 0, false, action.index)
			}

			is ItemLaunchAction.Play -> loadThen(
				screen,
				{ playbackHelper.itemsToPlay(context, action.item, action.allowIntros) },
				cannotPlay,
				{ items -> playbackLauncher.launch(context, items) },
			)

			is ItemLaunchAction.PlayChapter -> loadThen(
				screen,
				{ loadItem(action.itemId)?.let { playbackHelper.withParts(listOf(it)) } },
				cannotPlay,
				{ items -> playbackLauncher.launch(context, items, action.positionMs) },
			)

			is ItemLaunchAction.ChannelDetails ->
				navigationRepository.navigate(Destinations.channelDetails(action.programId, action.channelId, action.program))

			is ItemLaunchAction.PlayProgramChannel ->
				loadThen(screen, { loadItem(action.channelId) }, cannotPlay, { channel -> playbackLauncher.launch(context, listOf(channel)) })

			is ItemLaunchAction.TuneChannel -> loadThen(
				screen,
				{ loadItem(action.channelId)?.let { channel -> playbackHelper.itemsToPlay(context, channel, allowIntros = false) } },
				cannotPlay,
				{ items -> playbackLauncher.launch(context, items) },
			)

			is ItemLaunchAction.PlayRecording ->
				loadThen(screen, { loadItem(action.itemId) }, cannotPlay, { item -> playbackLauncher.launch(context, listOf(item)) })

			is ItemLaunchAction.SeriesTimerDetails ->
				navigationRepository.navigate(Destinations.seriesTimerDetails(action.itemId, action.seriesTimer))

			ItemLaunchAction.LiveTvGuide -> navigationRepository.navigate(Destinations.liveTvGuide)
			ItemLaunchAction.LiveTvRecordings -> navigationRepository.navigate(Destinations.liveTvRecordings)
			ItemLaunchAction.LiveTvSeriesRecordings -> navigationRepository.navigate(Destinations.liveTvSeriesRecordings)
			ItemLaunchAction.LiveTvSchedule -> navigationRepository.navigate(Destinations.liveTvSchedule)
		}
	}

	/**
	 * Loads in the background, then acts; [onFailed] when loading fails, nothing when [owner] was left meanwhile. Another
	 * press while it loads takes its place, so pressing OK twice opens or plays only once.
	 */
	private fun <T : Any> loadThen(owner: LifecycleOwner, load: suspend () -> T?, onFailed: () -> Unit = {}, then: (T) -> Unit) {
		loading?.cancel()
		loading = owner.lifecycleScope.launch {
			val loaded = loadWhileStarted(owner.lifecycle, load)
			if (loaded != null) then(loaded)
			else if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) onFailed()
		}
	}

	private suspend fun loadItem(itemId: UUID): BaseItemDto? = try {
		withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = itemId).content }
	} catch (err: ApiClientException) {
		Timber.w(err, "Unable to load item %s", itemId)
		null
	}
}

/**
 * The result of [load], or null when [lifecycle] is no longer started once it arrives (screen hidden, app in the
 * background). Leaving the screen for good cancels the load itself, together with the lifecycle scope.
 */
internal suspend fun <T : Any> loadWhileStarted(lifecycle: Lifecycle, load: suspend () -> T?): T? =
	load()?.takeIf { lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }
