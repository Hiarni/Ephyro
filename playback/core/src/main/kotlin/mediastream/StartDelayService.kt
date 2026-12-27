package org.jellyfin.playback.core.mediastream

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import org.jellyfin.playback.core.plugin.PlayerCommandHandler
import org.jellyfin.playback.core.queue.QueueEntry
import timber.log.Timber
import kotlin.time.Duration

/**
 * Lets every stream wait for [delayFor] after it was given to the player, which loads it meanwhile (some screens need time to change
 * their mode). Leaving the stream ends the wait. So does playing or pausing, which then counts instead.
 */
class StartDelayService(
	private val delayFor: (QueueEntry) -> Duration,
	// Immediate: the player must be held in the main thread step that starts the stream, before the first frame
	private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) : PlayerCommandHandler() {
	private var start: Job? = null

	/** Whether the player is only held until the delay is over, not paused by anybody. */
	val isWaiting get() = start != null

	override suspend fun onInitialize() {
		manager.getService<MediaStreamService>()?.currentStream
			?.onEach { stream -> onStreamChanged(stream) }
			?.launchIn(coroutineScope + mainDispatcher)
	}

	private fun onStreamChanged(stream: PlayableMediaStream?) {
		start?.cancel()
		start = null

		val delay = stream?.queueEntry?.let(delayFor) ?: return
		if (delay <= Duration.ZERO) return

		Timber.i("Starting in $delay")
		manager.backend.pause()
		start = coroutineScope.launch(mainDispatcher) {
			delay(delay)
			start = null
			manager.backend.play()
		}
	}

	override fun onPlayPause() {
		start?.cancel()
		start = null
	}
}
