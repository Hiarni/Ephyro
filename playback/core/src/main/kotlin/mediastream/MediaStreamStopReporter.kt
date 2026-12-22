package org.jellyfin.playback.core.mediastream

import org.jellyfin.playback.core.plugin.PlayerService

/**
 * Optional service that tells the server when a stream stopped. For a live stream that report frees the tuner, so
 * [MediaStreamService] waits for it before it asks for another live stream.
 */
abstract class MediaStreamStopReporter : PlayerService() {
	/** Returns once the stop of [stream] was reported, right away when it already was. */
	abstract suspend fun awaitStopReported(stream: PlayableMediaStream)
}
