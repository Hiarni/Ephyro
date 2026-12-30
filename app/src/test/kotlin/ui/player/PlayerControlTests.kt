package org.jellyfin.androidtv.ui.player

import android.view.KeyEvent
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.preference.constant.PlayerControlsStyle
import org.jellyfin.androidtv.preference.constant.PlayerPauseView
import org.jellyfin.androidtv.ui.player.video.PauseLook
import org.jellyfin.androidtv.ui.player.video.PlayerButton
import org.jellyfin.androidtv.ui.player.video.PlayerCommand
import org.jellyfin.androidtv.ui.player.video.PlayerControlOptions
import org.jellyfin.androidtv.ui.player.video.PlayerControlState
import org.jellyfin.androidtv.ui.player.video.PlayerControlTarget
import org.jellyfin.androidtv.ui.player.video.PlayerKeyContext
import org.jellyfin.androidtv.ui.player.video.PlayerLayer
import org.jellyfin.androidtv.ui.player.video.PlayerMenu
import org.jellyfin.androidtv.ui.player.video.orderedPlayerButtons
import org.jellyfin.androidtv.ui.player.video.playerCommand
import org.jellyfin.androidtv.ui.player.video.seekSteps
import org.jellyfin.androidtv.ui.player.video.shownPlayerButtons
import org.jellyfin.androidtv.ui.player.video.storedPlayerButtons
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.jellyfin.androidtv.ui.player.video.shiftSteps

private const val OK = KeyEvent.KEYCODE_DPAD_CENTER
private const val LEFT = KeyEvent.KEYCODE_DPAD_LEFT
private const val RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT
private const val UP = KeyEvent.KEYCODE_DPAD_UP
private const val DOWN = KeyEvent.KEYCODE_DPAD_DOWN
private const val BACK = KeyEvent.KEYCODE_BACK

private class FakeTarget(override var live: Boolean = false) : PlayerControlTarget {
	override var paused = false
	override var position = 10.minutes
	override var duration = 60.minutes
	override var ready = true
	override val stepBack = 10.seconds
	override val stepForward = 30.seconds
	val calls = mutableListOf<String>()

	override fun play() { paused = false; calls += "play" }
	override fun pause() { paused = true; calls += "pause" }
	override fun seekTo(position: Duration) { this.position = position; calls += "seek $position" }
	override fun close() { calls += "close" }
	override fun next() { calls += "next" }
	override fun previous() { calls += "previous" }
	override fun changeChannel(up: Boolean) { calls += if (up) "up" else "down" }
	override fun skipSegment() { calls += "skip" }
	override fun shiftSubtitles(by: Duration) { calls += "shift $by" }
	override fun shiftAudio(by: Duration) { calls += "sound $by" }
}

private fun TestScope.state(target: FakeTarget, options: PlayerControlOptions = PlayerControlOptions()) =
	PlayerControlState(target, options, backgroundScope)

private fun PlayerControlState.press(key: Int): Boolean {
	val taken = onKey(key, KeyEvent.ACTION_DOWN, 0)
	onKey(key, KeyEvent.ACTION_UP, 0) shouldBe taken
	return taken
}

private fun TestScope.pass(time: Duration) {
	advanceTimeBy(time)
	runCurrent()
}

class PlayerControlTests : FunSpec({
	test("one OK pauses, one OK goes on, whatever the pause looks like") {
		for (view in PlayerPauseView.entries) for (style in PlayerControlsStyle.entries) runTest {
			val target = FakeTarget()
			val state = state(target, PlayerControlOptions(style = style, pauseView = view))
			state.press(OK) shouldBe true
			target.paused shouldBe true

			if (state.options.pauseLook in setOf(PauseLook.SLIM, PauseLook.NONE)) {
				state.layer shouldBe PlayerLayer.NONE
				state.press(OK)
			} else {
				// Play has the focus there: the key goes to the button
				state.layer shouldBe PlayerLayer.BAR
				state.press(OK) shouldBe false
				state.play()
			}
			target.paused shouldBe false
			state.layer shouldBe PlayerLayer.NONE
			target.calls shouldContainExactly listOf("pause", "play")
		}
	}

	test("the search for subtitles leads back step by step and does not outlive its video") {
		runTest {
			val state = state(FakeTarget())
			state.openMenu(PlayerMenu.SUBTITLES)
			state.openMenu(PlayerMenu.SUBTITLE_SEARCH)
			state.openMenu(PlayerMenu.SUBTITLE_LANGUAGE)
			state.closeMenu()
			state.menu shouldBe PlayerMenu.SUBTITLE_SEARCH
			state.closeMenu()
			state.menu shouldBe PlayerMenu.SUBTITLES
			state.onItemChanged()
			state.menu shouldBe PlayerMenu.SUBTITLES

			state.openMenu(PlayerMenu.SUBTITLE_SEARCH)
			state.onItemChanged()
			state.menu shouldBe null
			state.hide()
		}
	}

	test("back takes one thing away at a time and closes the player last") {
		runTest {
			val target = FakeTarget()
			val state = state(target)
			state.press(OK)
			state.openMenu(PlayerMenu.MORE)
			state.openMenu(PlayerMenu.SPEED)
			state.menus shouldContainExactly listOf(PlayerMenu.MORE, PlayerMenu.SPEED)
			state.press(BACK)
			state.menu shouldBe PlayerMenu.MORE
			state.press(BACK)
			state.menu shouldBe null
			state.press(BACK)
			state.layer shouldBe PlayerLayer.NONE
			target.calls shouldContainExactly listOf("pause")
			state.press(BACK)
			target.calls shouldContainExactly listOf("pause", "close")
		}
	}

	test("left and right jump once after the last press and the preview goes away") {
		runTest {
			val target = FakeTarget()
			val state = state(target)
			state.press(RIGHT)
			state.layer shouldBe PlayerLayer.SEEK
			pass(500.0.seconds / 1000)
			state.press(RIGHT)
			state.press(LEFT)
			state.seek?.target shouldBe 10.minutes + 50.seconds
			state.seek?.origin shouldBe 10.minutes
			pass(0.7.seconds)
			target.calls.shouldBeEmpty()
			pass(0.2.seconds)
			target.calls shouldContainExactly listOf("seek ${10.minutes + 50.seconds}")
			state.layer shouldBe PlayerLayer.SEEK
			pass(2.seconds)
			state.layer shouldBe PlayerLayer.NONE
			state.seek shouldBe null
		}
	}

	test("back cancels a jump, OK takes it at once") {
		runTest {
			val target = FakeTarget()
			val state = state(target)
			state.press(RIGHT)
			state.press(BACK)
			pass(5.seconds)
			target.calls.shouldBeEmpty()
			state.layer shouldBe PlayerLayer.NONE

			state.press(LEFT)
			state.press(OK)
			target.calls shouldContainExactly listOf("seek ${10.minutes - 10.seconds}")
			target.paused shouldBe false
		}
	}

	test("jumps stay inside the video") {
		runTest {
			val target = FakeTarget().apply { position = 5.seconds }
			val state = state(target)
			state.press(LEFT)
			state.seek?.target shouldBe Duration.ZERO
			target.position = 60.minutes - 10.seconds
			state.cancelSeek()
			state.press(RIGHT)
			state.seek?.target shouldBe 60.minutes - 1.seconds
		}
	}

	test("a held key jumps steadily and faster after a while") {
		seekSteps(0) shouldBe 1
		seekSteps(1) shouldBe 0
		seekSteps(3) shouldBe 1
		seekSteps(60) shouldBe 3
		seekSteps(61) shouldBe 0
	}

	test("on the seek bar the user has time, and leaving it takes the position") {
		runTest {
			val target = FakeTarget()
			val state = state(target)
			state.press(UP)
			state.onSeekbarFocus(true)
			state.press(RIGHT)
			pass(3.seconds)
			target.calls.shouldBeEmpty()
			state.layer shouldBe PlayerLayer.BAR
			state.onSeekbarFocus(false)
			target.calls shouldContainExactly listOf("seek ${10.minutes + 30.seconds}")
			state.seek shouldBe null
		}
	}

	test("the bar never hides with a position that was not taken") {
		runTest {
			val target = FakeTarget()
			val state = state(target)
			state.press(UP)
			state.onSeekbarFocus(true)
			state.press(RIGHT)
			state.hide()
			target.calls shouldContainExactly listOf("seek ${10.minutes + 30.seconds}")
		}
	}

	test("the controls hide after a while, but not with a menu or while paused") {
		runTest {
			val target = FakeTarget()
			val state = state(target)
			state.press(UP)
			pass(4.seconds)
			state.press(DOWN)
			pass(4.seconds)
			state.layer shouldBe PlayerLayer.BAR
			pass(2.seconds)
			state.layer shouldBe PlayerLayer.NONE

			state.openMenu(PlayerMenu.SUBTITLES)
			pass(1.minutes)
			state.menu shouldBe PlayerMenu.SUBTITLES
			state.closeMenu()
			state.pause()
			pass(1.minutes)
			state.layer shouldBe PlayerLayer.BAR
		}
	}

	test("a paused video keeps only the slim line when the user wants it so") {
		runTest {
			val state = state(FakeTarget(), PlayerControlOptions(stayWhilePaused = false))
			state.press(OK)
			state.layer shouldBe PlayerLayer.BAR
			pass(6.seconds)
			state.layer shouldBe PlayerLayer.NONE
		}
	}

	test("the release of a key from the screen before does nothing") {
		runTest {
			val target = FakeTarget()
			val state = state(target)
			state.onKey(OK, KeyEvent.ACTION_UP, 0) shouldBe true
			target.calls.shouldBeEmpty()
		}
	}

	test("holding OK does not toggle again and does not click the button that appears") {
		runTest {
			val target = FakeTarget()
			val state = state(target)
			state.onKey(OK, KeyEvent.ACTION_DOWN, 0) shouldBe true
			state.onKey(OK, KeyEvent.ACTION_DOWN, 1) shouldBe true
			state.onKey(OK, KeyEvent.ACTION_UP, 0) shouldBe true
			target.calls shouldContainExactly listOf("pause")
		}
	}

	test("the offer to skip takes OK and back, and goes away by itself") {
		runTest {
			val target = FakeTarget()
			val state = state(target)
			state.offerSkip(8.seconds)
			state.press(OK)
			target.calls shouldContainExactly listOf("skip")
			state.offerSkip(8.seconds)
			state.press(BACK)
			state.skipOffered shouldBe false
			target.calls shouldContainExactly listOf("skip")
			state.offerSkip(8.seconds)
			pass(9.seconds)
			state.skipOffered shouldBe false
		}
	}

	test("live TV has no jumps, down shows the channels and MENU the guide") {
		runTest {
			val target = FakeTarget(live = true)
			val state = state(target)
			state.press(RIGHT)
			state.seek shouldBe null
			state.layer shouldBe PlayerLayer.BAR
			state.hide()
			state.press(DOWN)
			state.layer shouldBe PlayerLayer.CHANNELS
			state.press(DOWN)
			state.layer shouldBe PlayerLayer.NONE
			state.press(KeyEvent.KEYCODE_MENU)
			state.layer shouldBe PlayerLayer.GUIDE
			state.press(OK) shouldBe false
			state.press(BACK)
			state.layer shouldBe PlayerLayer.NONE
			state.press(KeyEvent.KEYCODE_CHANNEL_UP)
			target.calls shouldContainExactly listOf("up")
		}
	}

	test("the guide key of a gamepad does nothing for a film") {
		playerCommand(KeyEvent.KEYCODE_BUTTON_Y, PlayerKeyContext()) shouldBe PlayerCommand.IGNORE
		playerCommand(KeyEvent.KEYCODE_BUTTON_Y, PlayerKeyContext(live = true)) shouldBe PlayerCommand.SHOW_GUIDE
		playerCommand(KeyEvent.KEYCODE_VOLUME_UP, PlayerKeyContext()) shouldBe PlayerCommand.PASS
	}

	test("back closes one thing after the other, the player last") {
		runTest {
			val target = FakeTarget()
			val state = state(target)
			state.show()
			state.openMenu(PlayerMenu.MORE)
			state.back()
			state.menu shouldBe null
			state.layer shouldBe PlayerLayer.BAR
			state.back()
			state.layer shouldBe PlayerLayer.NONE
			target.calls shouldBe emptyList()
			state.back()
			target.calls shouldContainExactly listOf("close")
		}
	}

	test("left and right move the subtitles until OK or back, the video goes on") {
		runTest {
			val target = FakeTarget()
			val state = state(target)
			state.open(PlayerLayer.SUBTITLE_SHIFT)
			state.press(RIGHT)
			state.press(LEFT)
			state.press(UP) shouldBe true
			pass(60.seconds)
			state.layer shouldBe PlayerLayer.SUBTITLE_SHIFT
			state.press(OK)
			state.layer shouldBe PlayerLayer.NONE
			target.calls shouldContainExactly listOf("shift 100ms", "shift -100ms")

			state.open(PlayerLayer.SUBTITLE_SHIFT)
			state.back()
			state.layer shouldBe PlayerLayer.NONE
			state.open(PlayerLayer.SUBTITLE_SHIFT)
			state.onItemChanged()
			state.layer shouldBe PlayerLayer.NONE
			(0..5).map(::shiftSteps) shouldBe listOf(1, 0, 0, 1, 0, 0)
			shiftSteps(24) shouldBe 5
		}
	}

	test("left and right move the sound in smaller steps") {
		runTest {
			val target = FakeTarget()
			val state = state(target)
			state.open(PlayerLayer.AUDIO_SHIFT)
			state.press(RIGHT)
			state.press(LEFT)
			state.press(OK)
			state.layer shouldBe PlayerLayer.NONE
			target.calls shouldContainExactly listOf("sound 50ms", "sound -50ms")
			state.open(PlayerLayer.AUDIO_SHIFT)
			state.onItemChanged()
			state.layer shouldBe PlayerLayer.NONE
		}
	}

	test("the button to skip goes on behind the part and closes the controls, also in a pause") {
		runTest {
			val target = FakeTarget()
			val state = state(target)
			state.press(OK)
			state.skip()
			target.calls shouldContainExactly listOf("pause", "skip", "play")
			state.layer shouldBe PlayerLayer.NONE
		}
	}

	test("a pause without anything on the picture still opens the controls with up and down") {
		runTest {
			val target = FakeTarget()
			val state = state(target, PlayerControlOptions(pauseView = PlayerPauseView.NONE))
			state.press(OK)
			state.layer shouldBe PlayerLayer.NONE
			state.onPausedChanged(true)
			state.layer shouldBe PlayerLayer.NONE
			state.press(UP)
			state.layer shouldBe PlayerLayer.BAR
			target.paused shouldBe true
		}
	}

	test("a paused video goes on with OK, also while a skip is offered") {
		playerCommand(OK, PlayerKeyContext(skipOffered = true)) shouldBe PlayerCommand.SKIP_SEGMENT
		playerCommand(OK, PlayerKeyContext(skipOffered = true, paused = true)) shouldBe PlayerCommand.TOGGLE_PLAY
		// The offer is hidden there
		playerCommand(OK, PlayerKeyContext(layer = PlayerLayer.SEEK, skipOffered = true)) shouldBe PlayerCommand.TOGGLE_PLAY
	}

	test("OK on the seek bar plays and pauses a video of unknown length") {
		val context = PlayerKeyContext(layer = PlayerLayer.BAR, onSeekbar = true, seekable = false)
		playerCommand(OK, context) shouldBe PlayerCommand.TOGGLE_PLAY
		playerCommand(KeyEvent.KEYCODE_DPAD_LEFT, context) shouldBe PlayerCommand.PASS
	}

	test("no jump until the stream of the video is there: the one before still plays") {
		runTest {
			val target = FakeTarget().apply { ready = false }
			val state = state(target)
			state.press(RIGHT)
			target.ready = true
			pass(5.seconds)
			target.calls.shouldBeEmpty()
			state.press(RIGHT)
			pass(5.seconds)
			target.calls shouldBe listOf("seek ${10.minutes + 30.seconds}")
		}
	}

	test("another video hides the bar again after a jump at the end, and leaves its own offer to skip") {
		runTest {
			val state = state(FakeTarget(), PlayerControlOptions(hideAfter = 3.seconds))
			state.press(UP)
			state.onSeekbarFocus(true)
			state.press(RIGHT)
			state.offerSkip(8.seconds)
			state.onItemChanged()
			state.skipOffered shouldBe true
			pass(4.seconds)
			state.layer shouldBe PlayerLayer.NONE
		}
	}

	test("another video drops a jump of the one before") {
		runTest {
			val target = FakeTarget()
			val state = state(target)
			state.press(RIGHT)
			state.onItemChanged()
			pass(5.seconds)
			target.calls.shouldBeEmpty()
			state.layer shouldBe PlayerLayer.NONE
		}
	}

	test("the chosen buttons are stored and read back") {
		shownPlayerButtons("") shouldBe PlayerButton.inBar
		shownPlayerButtons(storedPlayerButtons(emptySet())) shouldBe emptySet()
		shownPlayerButtons(storedPlayerButtons(setOf(PlayerButton.ZOOM))) shouldBe setOf(PlayerButton.ZOOM)
		shownPlayerButtons("ZOOM,GONE") shouldBe setOf(PlayerButton.ZOOM)
		orderedPlayerButtons("ZOOM,AUDIO").filter { it == PlayerButton.ZOOM || it == PlayerButton.AUDIO } shouldContainExactly
			listOf(PlayerButton.ZOOM, PlayerButton.AUDIO)
	}
})
