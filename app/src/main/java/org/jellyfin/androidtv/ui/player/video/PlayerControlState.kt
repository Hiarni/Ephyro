package org.jellyfin.androidtv.ui.player.video

import android.view.KeyEvent
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** What the controls ask of the player behind them. */
@Suppress("TooManyFunctions")
interface PlayerControlTarget {
	val live: Boolean
	val paused: Boolean
	val position: Duration

	/** Whether the player shows this video already. Until its stream is there the one before goes on: no place to jump to yet. */
	val ready: Boolean get() = true

	/** Zero while it is not known. */
	val duration: Duration
	val stepBack: Duration
	val stepForward: Duration

	fun play()
	fun pause()
	fun seekTo(position: Duration)
	fun close()
	fun next()
	fun previous()
	fun changeChannel(up: Boolean)

	/** Skip what was offered. */
	fun skipSegment()

	/** Subtitles come later by [by], or earlier. */
	fun shiftSubtitles(by: Duration)

	/** The sound comes later than the picture by [by], or earlier. */
	fun shiftAudio(by: Duration)
}

private val subtitleSearchMenus = setOf(PlayerMenu.SUBTITLE_SEARCH, PlayerMenu.SUBTITLE_LANGUAGE)

/** The menus of the player. [MORE] leads to the others. */
enum class PlayerMenu { MORE, SUBTITLES, AUDIO, SLEEP_TIMER, SPEED, QUALITY, ZOOM, RECORD, SUBTITLE_SEARCH, SUBTITLE_LANGUAGE }

/** A jump the user is choosing or has just chosen: from [origin] to [target]. */
@Immutable
data class PlayerSeek(
	val origin: Duration,
	val target: Duration,
	/** The player has not gone there yet. */
	val pending: Boolean,
)

/**
 * What is on the screen of the video player and what the keys do with it. It knows nothing of the engine ([target]) nor of how
 * things look. Main thread only; [scope] runs its delays.
 */
@Stable
@Suppress("TooManyFunctions")
class PlayerControlState(
	private val target: PlayerControlTarget,
	val options: PlayerControlOptions,
	private val scope: CoroutineScope,
) {
	companion object {
		/** The real jump waits for the last press of a run. */
		private val SEEK_CONFIRM = 800.milliseconds

		/** On the seek bar of the controls there is time to look at the pictures. */
		private val SEEKBAR_CONFIRM = 4.seconds

		/** The preview is still there for a moment after the jump. */
		private val SEEK_LINGER = 1700.milliseconds

		/** Not right at the end, that would end the video. */
		private val END_MARGIN = 1.seconds

		private val SUBTITLE_STEP = 100.milliseconds
		private val AUDIO_STEP = 50.milliseconds

		private val layersOfItem = setOf(PlayerLayer.SEEK, PlayerLayer.CHAPTERS, PlayerLayer.SUBTITLE_SHIFT, PlayerLayer.AUDIO_SHIFT)
	}

	var layer by mutableStateOf(PlayerLayer.NONE)
		private set

	/** The open menu is the last one, back leads to the one before. */
	var menus by mutableStateOf(emptyList<PlayerMenu>())
		private set
	val menu: PlayerMenu? get() = menus.lastOrNull()

	var seek by mutableStateOf<PlayerSeek?>(null)
		private set
	var skipOffered by mutableStateOf(false)
		private set
	var infoVisible by mutableStateOf(false)
		private set

	/** The seek bar of the controls has the focus. */
	var onSeekbar by mutableStateOf(false)
		private set

	private var hideJob: Job? = null
	private var seekJob: Job? = null
	private var skipJob: Job? = null

	/** Keys whose press this took: their release belongs to it too. */
	private val taken = mutableSetOf<Int>()

	/** Keys whose press what has the focus got. A release without one began on another screen. */
	private val passed = mutableSetOf<Int>()

	private val seekable get() = !target.live && target.ready && target.duration > Duration.ZERO

	/** Whether the page about the video stands in for the plain bar. */
	fun showsPage(paused: Boolean) = paused && !target.live && options.pauseLook == PauseLook.INFO

	private fun context() = PlayerKeyContext(
		layer = layer,
		menuOpen = menus.isNotEmpty(),
		live = target.live,
		seekable = seekable,
		seekPending = seek?.pending == true,
		onSeekbar = onSeekbar,
		skipOffered = skipOffered,
		paused = target.paused,
	)

	/** The system says back: newer versions of Android have no key for it. */
	fun back() {
		run(playerCommand(KeyEvent.KEYCODE_BACK, context()))
		touch()
	}

	/** Takes a key before anything on the screen does. Returns whether it did. */
	fun onKey(keyCode: Int, action: Int, repeat: Int): Boolean = when (action) {
		KeyEvent.ACTION_DOWN -> onKeyDown(keyCode, repeat)
		KeyEvent.ACTION_UP -> if (keyCode in passed) {
			passed -= keyCode
			false
		} else {
			// Of a press that began on the screen before, too: it must not close or click anything here
			taken -= keyCode
			true
		}

		else -> false
	}

	private fun onKeyDown(keyCode: Int, repeat: Int): Boolean {
		// The rest of a press belongs to who got its start, whatever is on the screen by now
		if (repeat > 0 && keyCode in passed) {
			touch()
			return false
		}
		val command = playerCommand(keyCode, context())
		if (command == PlayerCommand.PASS) {
			if (repeat > 0 && keyCode in taken) return true
			passed += keyCode
			touch()
			return false
		}
		taken += keyCode
		when {
			command == PlayerCommand.SEEK_BACK || command == PlayerCommand.SEEK_FORWARD ->
				step(forward = command == PlayerCommand.SEEK_FORWARD, steps = seekSteps(repeat))

			command == PlayerCommand.SHIFT_EARLIER || command == PlayerCommand.SHIFT_LATER -> {
				val steps = shiftSteps(repeat).let { if (command == PlayerCommand.SHIFT_LATER) it else -it }
				if (steps != 0) {
					if (layer == PlayerLayer.AUDIO_SHIFT) target.shiftAudio(AUDIO_STEP * steps)
					else target.shiftSubtitles(SUBTITLE_STEP * steps)
				}
			}

			repeat == 0 -> run(command)
		}
		touch()
		return true
	}

	@Suppress("CyclomaticComplexMethod")
	private fun run(command: PlayerCommand) = when (command) {
		PlayerCommand.TOGGLE_PLAY -> if (target.paused) play() else pause()
		PlayerCommand.PLAY -> play()
		PlayerCommand.PAUSE -> pause()
		PlayerCommand.CLOSE -> target.close()
		PlayerCommand.HIDE -> hide()
		PlayerCommand.SHOW_BAR -> show()
		PlayerCommand.CONFIRM_SEEK -> {
			confirmSeek()
			if (target.paused) play() else Unit
		}
		PlayerCommand.CANCEL_SEEK -> cancelSeek()
		PlayerCommand.SKIP_SEGMENT -> {
			withdrawSkip()
			target.skipSegment()
		}
		PlayerCommand.DISMISS_SKIP -> withdrawSkip()
		PlayerCommand.CLOSE_MENU -> closeMenu()
		PlayerCommand.NEXT -> target.next()
		PlayerCommand.PREVIOUS -> target.previous()
		PlayerCommand.CHANNEL_UP -> target.changeChannel(up = true)
		PlayerCommand.CHANNEL_DOWN -> target.changeChannel(up = false)
		PlayerCommand.SHOW_CHANNELS -> open(PlayerLayer.CHANNELS)
		PlayerCommand.SHOW_GUIDE -> open(PlayerLayer.GUIDE)
		PlayerCommand.SUBTITLES -> openMenu(PlayerMenu.SUBTITLES)
		PlayerCommand.AUDIO -> openMenu(PlayerMenu.AUDIO)
		PlayerCommand.MORE -> openMenu(PlayerMenu.MORE)
		PlayerCommand.INFO -> toggleInfo()
		PlayerCommand.PASS, PlayerCommand.IGNORE, PlayerCommand.SEEK_BACK, PlayerCommand.SEEK_FORWARD,
		PlayerCommand.SHIFT_EARLIER, PlayerCommand.SHIFT_LATER -> Unit
	}

	// Playing

	/** Go on, and out of the way: who presses play wants to see the video. */
	fun play() {
		confirmSeek()
		target.play()
		if (layer == PlayerLayer.BAR || layer == PlayerLayer.SEEK) hide()
	}

	fun pause() {
		confirmSeek()
		if (!target.paused) target.pause()
		if (target.live) return touch()
		if (layer == PlayerLayer.NONE || layer == PlayerLayer.SEEK) {
			endSeek()
			if (options.pauseLook.opensControls) show()
		}
	}

	// Layers

	fun show() = open(PlayerLayer.BAR)

	fun open(next: PlayerLayer) {
		confirmSeek()
		endSeek()
		if (next != PlayerLayer.BAR) menus = emptyList()
		layer = next
		touch()
	}

	fun hide() {
		confirmSeek()
		endSeek()
		menus = emptyList()
		onSeekbar = false
		layer = PlayerLayer.NONE
		hideJob?.cancel()
	}

	/** The controls stay for another while. */
	fun touch() {
		hideJob?.cancel()
		// The rows, the guide and the menus stay until they are closed
		if (layer != PlayerLayer.BAR || menus.isNotEmpty()) return
		hideJob = scope.launch {
			delay(options.hideAfter)
			val stays = seek != null || (target.paused && options.stayWhilePaused && !target.live)
			if (stays) return@launch
			hide()
		}
	}

	fun toggleInfo() {
		infoVisible = !infoVisible
	}

	/** Another video or channel plays: a jump belongs to the one before. An offer to skip is withdrawn by who made it. */
	fun onItemChanged() {
		seekJob?.cancel()
		seek = null
		if (layer in layersOfItem) layer = PlayerLayer.NONE
		// What was found is for the video before
		if (menus.any { it in subtitleSearchMenus }) menus = emptyList()
		// The jump kept the bar from hiding
		touch()
	}

	/** Playback went on or stopped by itself or from outside, for example with the phone. */
	fun onPausedChanged(paused: Boolean) {
		if (target.live) return
		if (paused && layer == PlayerLayer.NONE && options.pauseLook.opensControls) show()
		else touch()
	}

	// Menus

	fun openMenu(menu: PlayerMenu) {
		if (layer != PlayerLayer.BAR) open(PlayerLayer.BAR)
		confirmSeek()
		val opensAnother = menus.lastOrNull() == PlayerMenu.MORE && menu != PlayerMenu.MORE
		menus = if (opensAnother || menu in subtitleSearchMenus) menus + menu else listOf(menu)
		touch()
	}

	fun closeMenu() {
		menus = menus.dropLast(1)
		touch()
	}

	fun closeMenus() {
		menus = emptyList()
		touch()
	}

	// Seeking

	fun onSeekbarFocus(focused: Boolean) {
		if (onSeekbar == focused) return
		onSeekbar = focused
		// Moving on takes the chosen position, like OK
		if (!focused && layer == PlayerLayer.BAR) {
			confirmSeek()
			endSeek()
		}
	}

	private fun step(forward: Boolean, steps: Int) {
		if (steps == 0 || !seekable) return
		val current = seek
		val position = target.position
		// A run goes on from where it is heading, a new one from where the player is
		val origin = current?.takeIf { it.pending }?.origin ?: position
		val from = current?.takeIf { it.pending }?.target ?: position
		val by = (if (forward) target.stepForward else -target.stepBack) * steps
		moveTo(origin, from + by)
	}

	private fun moveTo(origin: Duration, position: Duration) {
		val end = (target.duration - END_MARGIN).coerceAtLeast(Duration.ZERO)
		seek = PlayerSeek(origin, position.coerceIn(Duration.ZERO, end), pending = true)
		if (layer == PlayerLayer.NONE) layer = PlayerLayer.SEEK
		seekJob?.cancel()
		seekJob = scope.launch {
			delay(if (layer == PlayerLayer.BAR && onSeekbar) SEEKBAR_CONFIRM else SEEK_CONFIRM)
			confirmSeek()
		}
	}

	/** Go where the user chose, if there is something to confirm. */
	fun confirmSeek() {
		val chosen = seek?.takeIf { it.pending } ?: return
		seek = chosen.copy(pending = false)
		target.seekTo(chosen.target)
		seekJob?.cancel()
		seekJob = scope.launch {
			delay(SEEK_LINGER)
			endSeek()
		}
	}

	fun cancelSeek() {
		seekJob?.cancel()
		seek = null
		if (layer == PlayerLayer.SEEK) layer = PlayerLayer.NONE
		touch()
	}

	private fun endSeek() {
		if (seek?.pending == true) return
		seekJob?.cancel()
		seek = null
		if (layer == PlayerLayer.SEEK) layer = PlayerLayer.NONE
		touch()
	}

	/** The buttons for jumping: one step, taken with the last press like with the keys. */
	fun jump(forward: Boolean) = step(forward, steps = 1)

	/** Play from [position], picked from a list. */
	fun playFrom(position: Duration) {
		cancelSeek()
		target.seekTo(position)
		target.play()
		hide()
	}

	// Skipping a part

	fun offerSkip(time: Duration) {
		skipOffered = true
		skipJob?.cancel()
		skipJob = scope.launch {
			delay(time)
			skipOffered = false
		}
	}

	/** The button for it in the controls: the video goes on behind that part. */
	fun skip() {
		cancelSeek()
		withdrawSkip()
		target.skipSegment()
		if (target.paused) target.play()
		hide()
	}

	fun withdrawSkip() {
		skipJob?.cancel()
		skipOffered = false
	}
}
