package org.jellyfin.playback.media3.exoplayer

import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.audio.AudioSink
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import java.nio.ByteBuffer
import kotlin.time.Duration.Companion.milliseconds

class AudioShiftTests : FunSpec({
	val buffer = ByteBuffer.allocate(0)
	var heard = 0L
	var speed = 1f
	val sink = mockk<AudioSink>(relaxed = true) {
		every { getCurrentPositionUs(any()) } answers { heard }
		every { playbackParameters } answers { PlaybackParameters(speed) }
	}

	test("the picture runs ahead of a late sound and behind an early one") {
		val shift = AudioShift()
		val shifted = ShiftedAudioSink(sink, shift)
		shifted.handleBuffer(buffer, 1_000_000, 1)
		heard = 5_000_000
		shifted.getCurrentPositionUs(false) shouldBe 5_000_000
		shift.delay = 200.milliseconds
		shifted.getCurrentPositionUs(false) shouldBe 5_200_000
		shift.delay = (-200).milliseconds
		shifted.getCurrentPositionUs(false) shouldBe 4_800_000
	}

	test("the picture waits where the player jumped to, never before it") {
		val shift = AudioShift().apply { delay = (-300).milliseconds }
		val shifted = ShiftedAudioSink(sink, shift)
		shifted.handleBuffer(buffer, 1_000_000, 1)
		heard = 1_100_000
		shifted.getCurrentPositionUs(false) shouldBe 1_000_000
		heard = 1_500_000
		shifted.getCurrentPositionUs(false) shouldBe 1_200_000

		// Back to the beginning
		shifted.flush()
		shifted.handleBuffer(buffer, 0, 1)
		heard = 100_000
		shifted.getCurrentPositionUs(false) shouldBe 0
	}

	test("the shift stays the same for the ear at another speed") {
		val shifted = ShiftedAudioSink(sink, AudioShift().apply { delay = 200.milliseconds })
		shifted.handleBuffer(buffer, 1_000_000, 1)
		heard = 5_000_000
		speed = 2f
		shifted.getCurrentPositionUs(false) shouldBe 5_400_000
		speed = 1f
	}

	test("an unknown position stays unknown") {
		val shifted = ShiftedAudioSink(sink, AudioShift().apply { delay = 200.milliseconds })
		shifted.handleBuffer(buffer, 0, 1)
		heard = AudioSink.CURRENT_POSITION_NOT_SET
		shifted.getCurrentPositionUs(false) shouldBe AudioSink.CURRENT_POSITION_NOT_SET
	}
})
