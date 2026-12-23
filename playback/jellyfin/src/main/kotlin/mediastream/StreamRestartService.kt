package org.jellyfin.playback.jellyfin.mediastream

import kotlin.time.Duration
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import org.jellyfin.playback.core.mediastream.MediaStreamService
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.plugin.PlayerService
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.sdk.model.extensions.inWholeTicks
import timber.log.Timber

/**
 * Requests the stream of the playing entry again with other [StreamOptions] and goes on where it was: after an error, for other
 * tracks, or at another position. Main thread only.
 *
 * Several restarts at once add up: each one changes the options left by the one before, and only the newest answer plays (see
 * [MediaStreamService.refreshStream]).
 */
class StreamRestartService(
	private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
) : PlayerService() {
	private class Restart(val entry: QueueEntry, var position: Duration?)

	private var restart: Restart? = null

	/** Whether a new stream for [entry] is on its way. The old one may still play, or fail, until then. */
	fun isRestarting(entry: QueueEntry): Boolean = restart?.entry === entry

	/** A seek while a new stream for [entry] is on its way: that one goes on at [position] too. */
	fun moveTo(entry: QueueEntry, position: Duration) {
		restart?.takeIf { it.entry === entry }?.position = position
	}

	/**
	 * Request the stream of [entry] again with its options changed by [change]. Playback goes on at [position], or without one
	 * where the old stream is when the new one takes over. Live TV has no position. Returns false when [entry] is not current or
	 * has no options (music).
	 */
	fun restart(entry: QueueEntry, position: Duration? = null, change: (StreamOptions) -> StreamOptions): Boolean {
		val options = entry.streamOptions ?: return false
		val mediaStreamService = manager.getService<MediaStreamService>() ?: return false
		if (manager.queue.entry.value !== entry) return false

		val live = entry.baseItem?.isLiveTvChannel == true
		// A position an unfinished restart is heading to is not lost when another one follows
		val target = position ?: restart?.takeIf { it.entry === entry }?.position
		val startTicks = if (live) null else (target ?: state.positionInfo.active).inWholeTicks
		entry.streamOptions = change(options).copy(startTicks = startTicks)
		Timber.i("Restarting stream of $entry at $target with ${entry.streamOptions}")

		val restart = Restart(entry, target.takeUnless { live })
		this.restart = restart
		coroutineScope.launch(mainDispatcher) {
			try {
				var paused = false
				val restarted = mediaStreamService.refreshStream(entry) {
					paused = state.playState.value == PlayState.PAUSED && !state.buffering.value
					if (live) null else restart.position ?: state.positionInfo.active
				}
				// The backend plays what it gets, in the step after this one: a paused video stays paused
				if (restarted && paused) {
					yield()
					if (manager.queue.entry.value === entry) state.pause()
				}
			} finally {
				if (this@StreamRestartService.restart === restart) this@StreamRestartService.restart = null
			}
		}
		return true
	}
}
