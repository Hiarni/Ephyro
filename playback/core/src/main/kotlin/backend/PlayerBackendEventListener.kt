package org.jellyfin.playback.core.backend

import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.model.PlayState
import kotlin.time.Duration

abstract class PlayerBackendEventListener {
	open fun onPlayStateChange(state: PlayState, stream: PlayableMediaStream?, position: Duration?) = Unit

	/** Playback should go on but waits for data ([buffering]), or no longer. Meanwhile the play state is PAUSED. */
	open fun onBufferingChange(buffering: Boolean) = Unit
	open fun onVideoSizeChange(width: Int, height: Int, pixelRatio: Float) = Unit
	open fun onMediaStreamEnd(mediaStream: PlayableMediaStream, position: Duration) = Unit
	open fun onMediaStreamReplaced(mediaStream: PlayableMediaStream, position: Duration) = Unit
}
