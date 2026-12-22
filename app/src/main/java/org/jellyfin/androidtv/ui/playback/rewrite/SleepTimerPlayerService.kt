package org.jellyfin.androidtv.ui.playback.rewrite

import android.content.Context
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.SleepTimer
import org.jellyfin.playback.core.PlayerState
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.plugin.PlayerService
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.sdk.model.api.BaseItemDto
import java.time.Instant
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The [SleepTimer] for the new player: while playing it checks the timer like the legacy player does on progress, and pauses once
 * when it runs out. The timer itself stays the shared singleton, so it keeps counting across items and players.
 *
 * The music path (see [isMusicPath]) is left alone: music always plays in this player, also with the new video player switched off,
 * and a timer set in a video never paused it, nor a video a mixed list brought along. The timer then stays as it is for the next
 * video, as before. [isMusicPath] tells for the playing item.
 */
class SleepTimerPlayerService(
	private val isMusicPath: (BaseItemDto?) -> Boolean,
	private val onExpired: () -> Unit = {},
	private val clock: () -> Instant = Instant::now,
	private val tickInterval: Duration = 1.seconds,
	private val mainContext: CoroutineContext = Dispatchers.Main,
) : PlayerService() {
	companion object {
		/**
		 * Shows the same toast as the legacy player when the timer pauses playback.
		 */
		fun withToast(context: Context, isMusicPath: (BaseItemDto?) -> Boolean) = SleepTimerPlayerService(
			isMusicPath = isMusicPath,
			onExpired = { Toast.makeText(context, R.string.sleep_timer_expired, Toast.LENGTH_LONG).show() },
		)
	}

	override suspend fun onInitialize() = runTicker(state) { manager.queue.entry.value?.baseItem }

	/**
	 * Check the timer every [tickInterval] while [player] plays [currentItem], on the main thread like the player itself.
	 */
	internal suspend fun runTicker(player: PlayerState, currentItem: () -> BaseItemDto?) {
		player.playState.collectLatest { playState ->
			if (playState != PlayState.PLAYING) return@collectLatest

			while (true) {
				delay(tickInterval)
				withContext(mainContext) { checkProgress(player, currentItem()) }
			}
		}
	}

	/**
	 * Pause [player] when it plays [item] and the timer ran out, like the legacy player on progress. The music path never consumes
	 * the timer. Returns true when it paused.
	 */
	fun checkProgress(player: PlayerState, item: BaseItemDto?): Boolean {
		if (player.playState.value != PlayState.PLAYING) return false
		if (isMusicPath(item)) return false
		if (!SleepTimer.consumeIfDue(clock())) return false

		player.pause()
		onExpired()
		return true
	}

	/**
	 * True when playback should stop instead of moving on after [itemId] ended. Prepared for the end-of-item handling, which is
	 * not wired yet.
	 */
	fun consumeAtEndOf(itemId: UUID?): Boolean = SleepTimer.consumeAtEndOf(itemId)
}
