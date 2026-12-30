package org.jellyfin.androidtv.di

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.SystemClock
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.preference.marksWatched
import org.jellyfin.androidtv.ui.InteractionTrackerViewModel
import org.jellyfin.androidtv.ui.browsing.MainActivity
import org.jellyfin.androidtv.ui.livetv.LiveTvRepository
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.playback.PlaybackLauncher
import org.jellyfin.androidtv.ui.playback.VideoParts
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.androidtv.ui.playback.rewrite.EndOfItemService
import org.jellyfin.androidtv.ui.playback.rewrite.LiveTvPlayerService
import org.jellyfin.androidtv.ui.playback.rewrite.PlaybackRefreshService
import org.jellyfin.androidtv.ui.playback.rewrite.RewriteMediaManager
import org.jellyfin.androidtv.ui.playback.rewrite.SleepTimerPlayerService
import org.jellyfin.androidtv.ui.playback.rewrite.isMusicPath
import org.jellyfin.androidtv.ui.playback.rewrite.onStopReported
import org.jellyfin.androidtv.ui.playback.segment.EpisodesInARow
import org.jellyfin.androidtv.ui.playback.segment.EpisodesInARowService
import org.jellyfin.androidtv.ui.playback.segment.MediaSegmentRepository
import org.jellyfin.androidtv.util.AndroidVersion
import org.jellyfin.androidtv.util.profile.createDeviceProfile
import org.jellyfin.playback.core.mediastream.StartDelayService
import org.jellyfin.playback.core.playbackManager
import org.jellyfin.playback.core.plugin.playbackPlugin
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.jellyfinPlugin
import org.jellyfin.playback.jellyfin.playsession.LostStops
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.media3.exoplayer.ExoPlayerOptions
import org.jellyfin.playback.media3.exoplayer.SubtitleLook
import org.jellyfin.playback.media3.exoplayer.exoPlayerPlugin
import org.jellyfin.playback.media3.session.MediaSessionOptions
import org.jellyfin.playback.media3.session.media3SessionPlugin
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.okhttp.OkHttpFactory
import org.koin.android.ext.koin.androidContext
import org.koin.core.scope.Scope
import org.koin.dsl.module
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

val playbackModule = module {
	single { VideoQueueManager() }
	single { LostStops(ProcessLifecycleOwner.get().lifecycleScope) }
	single<MediaManager> { RewriteMediaManager(get(), get()) }

	single { PlaybackLauncher(get(), get(), get(), get(), get()) }

	single<HttpDataSource.Factory> {
		val okHttpFactory = get<OkHttpFactory>()
		val httpClientOptions = get<HttpClientOptions>().copy(
			// Disable request timeout for media playback as this causes issues with Live TV
			requestTimeout = Duration.ZERO
		)

		OkHttpDataSource.Factory(okHttpFactory.createClient(httpClientOptions))
	}

	single { createPlaybackManager() }
}

fun Scope.createPlaybackManager() = playbackManager(androidContext()) {
	val activityIntent = Intent(get(), MainActivity::class.java)
	val pendingIntent = PendingIntent.getActivity(get(), 0, activityIntent, PendingIntent.FLAG_IMMUTABLE)

	val notificationChannelId = "session"
	if (AndroidVersion.isAtLeastO) {
		val channel = NotificationChannel(
			notificationChannelId,
			notificationChannelId,
			NotificationManager.IMPORTANCE_LOW
		)
		channel.setShowBadge(false)
		NotificationManagerCompat.from(get()).createNotificationChannel(channel)
	}

	val userPreferences = get<UserPreferences>()
	val context = androidContext()
	// One factory for every session: the player compares it by identity and would rebuild itself for a new instance
	val httpDataSourceFactory = get<HttpDataSource.Factory>()
	// Read again whenever a playback session starts, so changed settings apply from the next item on without an app restart
	install(exoPlayerPlugin(context) {
		val bufferLength = userPreferences[UserPreferences.bufferLength]
		ExoPlayerOptions(
			preferFfmpeg = userPreferences[UserPreferences.preferExoPlayerFfmpeg],
			enableLibass = userPreferences[UserPreferences.assDirectPlay],
			enableDebugLogging = userPreferences[UserPreferences.debuggingEnabled],
			baseDataSourceFactory = httpDataSourceFactory,
			minBufferDuration = bufferLength.minBufferDuration,
			maxBufferDuration = bufferLength.maxBufferDuration,
			bufferForPlaybackDuration = bufferLength.bufferForPlaybackDuration,
			bufferForPlaybackAfterRebufferDuration = bufferLength.bufferForPlaybackAfterRebufferDuration,
			targetBufferBytes = bufferLength.targetBufferBytes(context),
			tunneling = userPreferences[UserPreferences.tunnelingEnabled],
			// Applied to videos only by the player, and not to those of the music path
			audioNightMode = userPreferences[UserPreferences.audioNightMode],
			audioDelay = userPreferences[UserPreferences.audioDelay].milliseconds,
			subtitleLook = SubtitleLook(
				textColor = userPreferences[UserPreferences.subtitlesTextColor].toInt(),
				backgroundColor = userPreferences[UserPreferences.subtitlesBackgroundColor].toInt(),
				outlineColor = userPreferences[UserPreferences.subtitleTextStrokeColor].toInt(),
				weight = userPreferences[UserPreferences.subtitlesTextWeight],
				size = userPreferences[UserPreferences.subtitlesTextSize],
				bottom = userPreferences[UserPreferences.subtitlesOffsetPosition],
			),
		)
	})

	val mediaSessionOptions = MediaSessionOptions(
		channelId = notificationChannelId,
		notificationId = 1,
		iconSmall = R.drawable.app_icon_foreground,
		openIntent = pendingIntent,
	)
	install(media3SessionPlugin(get(), mediaSessionOptions))

	val deviceProfileBuilder = { createDeviceProfile(androidContext(), userPreferences, get()) }
	// Segment action per type from the settings (skip, ask or nothing), read again for each item. The music path (music and anything
	// a mixed list brings along) skips intros as before, see isMusicPath
	val mediaSegmentRepository = get<MediaSegmentRepository>()
	val episodesInARow = EpisodesInARow { SystemClock.elapsedRealtime().milliseconds }
	install(playbackPlugin { provide(EpisodesInARowService(episodesInARow)) })
	val segmentActions = { entry: QueueEntry ->
		val musicPath = isMusicPath(entry)
		mediaSegmentRepository.getPlayerSegmentActions(musicPath, inARow = !musicPath && episodesInARow.started(entry.baseItem))
	}
	val languages = get<VideoQueueManager>().trackLanguages
	val dataRefreshService = get<DataRefreshService>()
	install(jellyfinPlugin(
		api = get(),
		deviceProfileBuilder = deviceProfileBuilder,
		segmentActions = segmentActions,
		lifecycle = ProcessLifecycleOwner.get().lifecycle,
		languages = languages,
		marksWatched = { item -> userPreferences.marksWatched(item.type) },
		accountOf = { api -> get<Jellyfin>().createApi(baseUrl = api.baseUrl, accessToken = api.accessToken, deviceInfo = api.deviceInfo) },
		lostStops = get(),
		onStopReported = { entry, told -> if (!isMusicPath(entry)) dataRefreshService.onStopReported(entry.baseItem?.id, told) },
	))

	// Delay before a video starts, read again for each stream
	val startDelay = { entry: QueueEntry ->
		(if (isMusicPath(entry)) 0 else userPreferences[UserPreferences.videoStartDelay]).milliseconds
	}
	install(playbackPlugin { provide(StartDelayService(startDelay)) })

	// Refresh markers for home rows, library grid and details page after playback
	install(playbackPlugin { provide(PlaybackRefreshService(dataRefreshService)) })

	// The shared sleep timer pauses the new player too, with a toast
	install(playbackPlugin { provide(SleepTimerPlayerService.withToast(context)) })

	// What follows a video that ended: next up, still watching, the next item or the end. The tracker needs this player itself, so it
	// is only looked up when an item ends
	install(playbackPlugin {
		provide(EndOfItemService(
			nextUpBehavior = { userPreferences[UserPreferences.nextUpBehavior] },
			stillWatchingDue = { get<InteractionTrackerViewModel>().getShowStillWatching() },
			stillWatchingDueAfter = { duration, item -> get<InteractionTrackerViewModel>().getShowStillWatchingAfter(duration, item) },
			isPart = get<VideoParts>()::contains,
		))
		provide(LiveTvPlayerService(get<ApiClient>(), get<LiveTvRepository>()))
	})

	// Options
	val userSettingPreferences = get<UserSettingPreferences>()
	defaultRewindAmount = { userSettingPreferences[UserSettingPreferences.skipBackLength].milliseconds }
	defaultFastForwardAmount = { userSettingPreferences[UserSettingPreferences.skipForwardLength].milliseconds }
}
