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
import org.jellyfin.playback.jellyfin.playsession.LostStops
import org.jellyfin.playback.jellyfin.playsession.PlaySessionService
import org.jellyfin.playback.jellyfin.playsession.PlaySessionSocketService
import org.jellyfin.playback.jellyfin.seek.SeekService
import org.jellyfin.playback.jellyfin.track.TrackLanguageMemory
import org.jellyfin.playback.jellyfin.track.TrackSelectionService
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.MediaSegmentType

/**
 * Jellyfin plugin that acts on media segments per type with the actions from [segmentActions], read for each entry when it starts.
 * [languages] keeps the audio and subtitle language chosen last. [marksWatched] tells whether an item watched to the end is marked so.
 * [accountOf], [lostStops] and [onStopReported]: see [PlaySessionService].
 */
fun jellyfinPlugin(
	api: ApiClient,
	deviceProfileBuilder: () -> DeviceProfile,
	segmentActions: (QueueEntry) -> Map<MediaSegmentType, MediaSegmentAction>,
	lifecycle: Lifecycle? = null,
	languages: TrackLanguageMemory = TrackLanguageMemory.InMemory(),
	marksWatched: (BaseItemDto) -> Boolean = { true },
	accountOf: (ApiClient) -> ApiClient = { it },
	lostStops: LostStops? = null,
	onStopReported: (entry: QueueEntry, told: Boolean) -> Unit = { _, _ -> },
) = playbackPlugin {
	provide(JellyfinMediaStreamResolver(api, deviceProfileBuilder, languages))

	val playSessionService = PlaySessionService(api, marksWatched = marksWatched, accountOf = accountOf, lostStops = lostStops, onStopReported = onStopReported)
	provide(playSessionService)
	provide(PlaySessionSocketService(api, playSessionService, lifecycle))

	val streamRestartService = StreamRestartService()
	provide(streamRestartService)
	provide(PlaybackEventService(streamRestartService))
	provide(TrackSelectionService(streamRestartService, languages))
	provide(SeekService(streamRestartService))

	provide(LyricsPlayerService(api))

	provide(MediaSegmentService(api, segmentActions))
}
