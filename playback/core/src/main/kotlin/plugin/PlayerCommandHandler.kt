package org.jellyfin.playback.core.plugin

import org.jellyfin.playback.core.PlayerState
import kotlin.time.Duration

/** Where a seek comes from, see [PlayerCommandHandler.onSeek]. */
enum class SeekKind {
	/** To a chosen position. */
	ABSOLUTE,

	/** Forward or back from the current position. */
	RELATIVE,

	/** Over a part of the item that is not wanted, near the end on to the next item. */
	SKIP,
}

/**
 * Service that hears of the commands given to [PlayerState] before the backend does. Every handler is asked, on the thread of the
 * caller (the main thread).
 */
abstract class PlayerCommandHandler : PlayerService() {
	/** Someone wants playback to go on, or to pause. The backend does so afterwards. */
	open fun onPlayPause() = Unit

	/** Someone wants playback to go on, asked after [onPlayPause]. */
	open fun onPlay() = Unit

	/** Seek to [to] and return true, or return false to leave it to the backend. */
	open fun onSeek(to: Duration, kind: SeekKind): Boolean = false
}
