package org.jellyfin.playback.jellyfin.mediastream

import kotlin.time.Duration
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import org.jellyfin.playback.core.mediastream.MediaStreamService
import org.jellyfin.playback.core.mediastream.StartDelayService
import org.jellyfin.playback.core.mediastream.StreamRefresh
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
	private class Restart(
		val entry: QueueEntry,
		var position: Duration?,
		/** The options of the stream that plays on when there is no new one, null when it has to be replaced. */
		val kept: StreamOptions?,
		val onKept: (() -> Unit)?,
	)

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
	 * has no options (music). With [keepOld] the old stream plays on, with its options, when the server has no other one; the
	 * newest [onKept] is called then.
	 */
	fun restart(
		entry: QueueEntry,
		position: Duration? = null,
		keepOld: Boolean = false,
		onKept: (() -> Unit)? = null,
		change: (StreamOptions) -> StreamOptions,
	): Boolean {
		val options = entry.streamOptions ?: return false
		val mediaStreamService = manager.getService<MediaStreamService>() ?: return false
		if (manager.queue.entry.value !== entry) return false

		val live = entry.baseItem?.isLiveTvChannel == true
		// A position an unfinished restart is heading to is not lost when another one follows
		val unfinished = restart?.takeIf { it.entry === entry }
		val target = position ?: unfinished?.position
		val startTicks = when {
			live -> null
			target != null -> target.inWholeTicks
			// Until the entry has its first stream the player is still at the entry before
			mediaStreamService.plays(entry) -> state.positionInfo.active.inWholeTicks
			else -> options.startTicks
		}
		entry.streamOptions = change(options).copy(startTicks = startTicks)
		Timber.i("Restarting stream of $entry at $target with ${entry.streamOptions}")

		val restart = Restart(
			entry = entry,
			position = target.takeUnless { live },
			kept = unfinished?.kept ?: options.takeIf { keepOld },
			onKept = onKept ?: unfinished?.onKept,
		)
		this.restart = restart
		coroutineScope.launch(mainDispatcher) {
			try {
				var paused = false
				val result = mediaStreamService.refreshStream(entry, keepOld = restart.kept != null) {
					val plays = mediaStreamService.plays(entry)
					// Loading, or held by the start delay, is not paused by the user
					paused = plays && state.playState.value == PlayState.PAUSED && !state.buffering.value &&
						manager.getService<StartDelayService>()?.isWaiting != true
					if (live) null else restart.position ?: if (plays) state.positionInfo.active else null
				}
				if (result != StreamRefresh.REPLACED && restart.kept != null && this@StreamRestartService.restart === restart) {
					entry.goBackTo(restart.kept)
					if (result == StreamRefresh.KEPT) restart.onKept?.invoke()
				}
				// The backend plays what it gets, in the step after this one: a paused video stays paused
				if (result == StreamRefresh.REPLACED && paused) {
					yield()
					if (manager.queue.entry.value === entry) state.pause()
				}
			} finally {
				if (this@StreamRestartService.restart === restart) this@StreamRestartService.restart = null
			}
		}
		return true
	}

	/** Allow again what the old stream was made with. The tracks stay, they may have been chosen while the new one was on its way. */
	private fun QueueEntry.goBackTo(kept: StreamOptions) {
		streamOptions = streamOptions?.copy(
			// An entry that was left starts at its beginning
			startTicks = kept.startTicks.takeIf { manager.queue.entry.value === this },
			enableDirectPlay = kept.enableDirectPlay,
		)
	}

	private fun MediaStreamService.plays(entry: QueueEntry) = currentStream.value?.queueEntry === entry
}
