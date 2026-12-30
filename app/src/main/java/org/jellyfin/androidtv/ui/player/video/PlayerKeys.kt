package org.jellyfin.androidtv.ui.player.video

import android.view.KeyEvent

/** What lies over the picture. A paused video without a layer shows the slim line. */
enum class PlayerLayer {
	NONE,

	/** Only the seek bar with the preview, while jumping with left and right. */
	SEEK,

	/** The controls; for a paused video the page about it when the settings say so. */
	BAR,
	CHAPTERS,
	CHANNELS,
	GUIDE,

	/** The slim bar that moves the subtitles in time, while the video goes on. */
	SUBTITLE_SHIFT,

	/** The same for the sound. */
	AUDIO_SHIFT,
}

/** What a key does in the player. */
enum class PlayerCommand {
	/** Nothing for the player: what has the focus gets the key. */
	PASS,

	/** Nothing at all. */
	IGNORE,
	TOGGLE_PLAY,
	PLAY,
	PAUSE,
	CLOSE,
	HIDE,
	SHOW_BAR,
	SEEK_BACK,
	SEEK_FORWARD,
	CONFIRM_SEEK,
	CANCEL_SEEK,
	SKIP_SEGMENT,
	DISMISS_SKIP,
	CLOSE_MENU,
	NEXT,
	PREVIOUS,
	CHANNEL_UP,
	CHANNEL_DOWN,
	SHOW_CHANNELS,
	SHOW_GUIDE,
	SUBTITLES,
	AUDIO,
	MORE,
	INFO,
	SHIFT_EARLIER,
	SHIFT_LATER,
}

/** The state of the player a key is judged by. */
data class PlayerKeyContext(
	val layer: PlayerLayer = PlayerLayer.NONE,
	val menuOpen: Boolean = false,
	val live: Boolean = false,
	/** Jumping is possible: a file with a known length. */
	val seekable: Boolean = true,
	/** A position was chosen that the player has not gone to yet. */
	val seekPending: Boolean = false,
	/** The seek bar of the controls has the focus. */
	val onSeekbar: Boolean = false,
	val skipOffered: Boolean = false,
	val paused: Boolean = false,
)

private val okKeys = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A)
private val backKeys = setOf(KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_ESCAPE)
private val forwardKeys = setOf(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_R2)
private val rewindKeys = setOf(KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_L2)

/** What [keyCode] does in the player that looks like [context]. */
fun playerCommand(keyCode: Int, context: PlayerKeyContext): PlayerCommand = when (keyCode) {
	KeyEvent.KEYCODE_MEDIA_STOP -> PlayerCommand.CLOSE
	in backKeys -> backCommand(context)
	else -> when {
		// The guide has keys of its own, PLAY changes to the selected channel there
		context.layer == PlayerLayer.GUIDE ->
			if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_GUIDE) PlayerCommand.HIDE else PlayerCommand.PASS

		else -> mediaCommand(keyCode, context) ?: directionCommand(keyCode, context)
	}
}

private fun backCommand(context: PlayerKeyContext): PlayerCommand = when {
	context.menuOpen -> PlayerCommand.CLOSE_MENU
	context.seekPending -> PlayerCommand.CANCEL_SEEK
	context.layer != PlayerLayer.NONE -> PlayerCommand.HIDE
	context.skipOffered -> PlayerCommand.DISMISS_SKIP
	else -> PlayerCommand.CLOSE
}

/** The keys that do the same whatever is on the screen. */
@Suppress("CyclomaticComplexMethod")
private fun mediaCommand(keyCode: Int, context: PlayerKeyContext): PlayerCommand? = when (keyCode) {
	KeyEvent.KEYCODE_MEDIA_PLAY -> if (context.seekPending) PlayerCommand.CONFIRM_SEEK else PlayerCommand.PLAY
	KeyEvent.KEYCODE_MEDIA_PAUSE -> PlayerCommand.PAUSE
	KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE ->
		if (context.seekPending) PlayerCommand.CONFIRM_SEEK else PlayerCommand.TOGGLE_PLAY

	in forwardKeys -> if (context.seekable) PlayerCommand.SEEK_FORWARD else PlayerCommand.IGNORE
	in rewindKeys -> if (context.seekable) PlayerCommand.SEEK_BACK else PlayerCommand.IGNORE
	KeyEvent.KEYCODE_MEDIA_NEXT -> if (context.live) PlayerCommand.CHANNEL_UP else PlayerCommand.NEXT
	KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (context.live) PlayerCommand.CHANNEL_DOWN else PlayerCommand.PREVIOUS
	KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> if (context.live) PlayerCommand.CHANNEL_UP else PlayerCommand.IGNORE
	KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> if (context.live) PlayerCommand.CHANNEL_DOWN else PlayerCommand.IGNORE
	KeyEvent.KEYCODE_CAPTIONS -> PlayerCommand.SUBTITLES
	KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK -> PlayerCommand.AUDIO
	KeyEvent.KEYCODE_INFO -> PlayerCommand.INFO
	// Y of a gamepad is the guide too, but only where there is one
	KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_BUTTON_Y -> if (context.live) PlayerCommand.SHOW_GUIDE else PlayerCommand.IGNORE
	KeyEvent.KEYCODE_MENU -> when {
		context.menuOpen -> PlayerCommand.CLOSE_MENU
		context.live -> PlayerCommand.SHOW_GUIDE
		else -> PlayerCommand.MORE
	}

	else -> null
}

private fun directionCommand(keyCode: Int, context: PlayerKeyContext): PlayerCommand = when {
	context.menuOpen -> PlayerCommand.PASS
	context.layer == PlayerLayer.NONE || context.layer == PlayerLayer.SEEK -> withoutControls(keyCode, context)
	context.layer == PlayerLayer.BAR -> when {
		!context.onSeekbar -> PlayerCommand.PASS
		keyCode in okKeys -> if (context.seekPending) PlayerCommand.CONFIRM_SEEK else PlayerCommand.TOGGLE_PLAY
		!context.seekable -> PlayerCommand.PASS
		keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> PlayerCommand.SEEK_BACK
		keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> PlayerCommand.SEEK_FORWARD
		else -> PlayerCommand.PASS
	}

	context.layer == PlayerLayer.SUBTITLE_SHIFT || context.layer == PlayerLayer.AUDIO_SHIFT -> when (keyCode) {
		KeyEvent.KEYCODE_DPAD_LEFT -> PlayerCommand.SHIFT_EARLIER
		KeyEvent.KEYCODE_DPAD_RIGHT -> PlayerCommand.SHIFT_LATER
		in okKeys -> PlayerCommand.HIDE
		else -> PlayerCommand.IGNORE
	}

	// The rows of chapters and channels
	keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> PlayerCommand.HIDE
	else -> PlayerCommand.PASS
}

private fun withoutControls(keyCode: Int, context: PlayerKeyContext): PlayerCommand = when (keyCode) {
	in okKeys -> when {
		context.seekPending -> PlayerCommand.CONFIRM_SEEK
		// Only where the offer is to be seen, and a paused video goes on first
		context.skipOffered && context.layer == PlayerLayer.NONE && !context.paused -> PlayerCommand.SKIP_SEGMENT
		// Paused too: one press goes on playing, whatever the pause looks like. Up and down open the controls
		context.live -> PlayerCommand.SHOW_BAR
		else -> PlayerCommand.TOGGLE_PLAY
	}

	KeyEvent.KEYCODE_DPAD_LEFT -> if (context.seekable) PlayerCommand.SEEK_BACK else PlayerCommand.SHOW_BAR
	KeyEvent.KEYCODE_DPAD_RIGHT -> if (context.seekable) PlayerCommand.SEEK_FORWARD else PlayerCommand.SHOW_BAR
	KeyEvent.KEYCODE_DPAD_DOWN -> if (context.live) PlayerCommand.SHOW_CHANNELS else PlayerCommand.SHOW_BAR
	KeyEvent.KEYCODE_DPAD_UP -> PlayerCommand.SHOW_BAR
	else -> PlayerCommand.PASS
}

private const val SEEK_REPEAT_STRIDE = 3
private const val SEEK_FAST_AFTER_REPEATS = 60
private const val SEEK_FAST_STEPS = 3
private const val SHIFT_FAST_AFTER_REPEATS = 24
private const val SHIFT_FAST_STEPS = 5

/** How many steps a press of left or right moves the subtitles or the sound; a held key gets faster. */
fun shiftSteps(repeat: Int): Int = when {
	repeat % SEEK_REPEAT_STRIDE != 0 -> 0
	repeat >= SHIFT_FAST_AFTER_REPEATS -> SHIFT_FAST_STEPS
	else -> 1
}

/** How many steps a press of left or right jumps: a held key about six a second, after three seconds three at once. */
fun seekSteps(repeat: Int): Int = when {
	repeat % SEEK_REPEAT_STRIDE != 0 -> 0
	repeat >= SEEK_FAST_AFTER_REPEATS -> SEEK_FAST_STEPS
	else -> 1
}
