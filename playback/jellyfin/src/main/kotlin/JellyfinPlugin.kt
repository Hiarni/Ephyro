package org.jellyfin.playback.jellyfin

import androidx.lifecycle.Lifecycle
import org.jellyfin.playback.core.plugin.playbackPlugin
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.lyrics.LyricsPlayerService
import org.jellyfin.playback.jellyfin.mediasegment.MediaSegmentAction
import org.jellyfin.playback.jellyfin.mediasegment.MediaSegmentService
import org.jellyfin.playback.jellyfin.mediastream.JellyfinMediaStreamResolver
import org.jellyfin.playback.jellyfin.mediastream.StreamRestartService
import org.jellyfin.playback.jellyfin.playbackevent.PlaybackEventService
import org.jellyfin.playback.jellyfin.playsession.PlaySessionService
import org.jellyfin.playback.jellyfin.playsession.PlaySessionSocketService
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.MediaSegmentType

/**
 * Jellyfin plugin that skips every media segment of [mediaSegmentSkipTypes] automatically.
 */
fun jellyfinPlugin(
	api: ApiClient,
	deviceProfileBuilder: () -> DeviceProfile,
	mediaSegmentSkipTypes: Set<MediaSegmentType> = emptySet(),
	lifecycle: Lifecycle? = null,
) = createJellyfinPlugin(
	api = api,
	deviceProfileBuilder = deviceProfileBuilder,
	createMediaSegmentService = if (mediaSegmentSkipTypes.isNotEmpty()) {
		{ MediaSegmentService(api, mediaSegmentSkipTypes) }
	} else {
		null
	},
	lifecycle = lifecycle,
)

/**
 * Jellyfin plugin that acts on media segments per type with the actions from [segmentActions], read for each entry when it starts.
 */
fun jellyfinPlugin(
	api: ApiClient,
	deviceProfileBuilder: () -> DeviceProfile,
	segmentActions: (QueueEntry) -> Map<MediaSegmentType, MediaSegmentAction>,
	lifecycle: Lifecycle? = null,
) = createJellyfinPlugin(
	api = api,
	deviceProfileBuilder = deviceProfileBuilder,
	createMediaSegmentService = { MediaSegmentService(api, segmentActions) },
	lifecycle = lifecycle,
)

private fun createJellyfinPlugin(
	api: ApiClient,
	deviceProfileBuilder: () -> DeviceProfile,
	createMediaSegmentService: (() -> MediaSegmentService)?,
	lifecycle: Lifecycle?,
) = playbackPlugin {
	provide(JellyfinMediaStreamResolver(api, deviceProfileBuilder))

	val playSessionService = PlaySessionService(api)
	provide(playSessionService)
	provide(PlaySessionSocketService(api, playSessionService, lifecycle))

	val streamRestartService = StreamRestartService()
	provide(streamRestartService)
	provide(PlaybackEventService(streamRestartService))

	provide(LyricsPlayerService(api))

	if (createMediaSegmentService != null) provide(createMediaSegmentService())
}
