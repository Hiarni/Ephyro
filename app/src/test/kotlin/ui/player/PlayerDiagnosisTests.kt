package org.jellyfin.androidtv.ui.player

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.player.video.DiagnosisSample
import org.jellyfin.androidtv.ui.player.video.PlayerDiagnosis
import org.jellyfin.androidtv.ui.player.video.PlayerVerdict
import org.jellyfin.playback.core.backend.PlayerDiagnostics
import kotlin.time.Duration.Companion.seconds

private fun diagnosis(count: Int, waiting: Boolean = false, dropped: (Int) -> Int = { 0 }, buffered: (Int) -> Int = { 30 }) =
	(0 until count).fold(PlayerDiagnosis()) { all, second ->
		all.plus(
			DiagnosisSample(
				values = PlayerDiagnostics(
					shownFrames = second * 24,
					droppedFrames = dropped(second),
					audioGaps = 0,
					buffered = buffered(second).seconds,
					loadedBytes = second * 1_000_000L,
					frameRate = 24f,
					videoDecoder = null,
					audioPassthrough = null,
				),
				waiting = waiting,
				running = !waiting,
			)
		)
	}

class PlayerDiagnosisTests : FunSpec({
	test("says nothing before there are two looks, and keeps the last minute") {
		diagnosis(1).verdict(atEnd = false, live = false) shouldBe null
		diagnosis(1).bitsPerSecond shouldBe null
		diagnosis(100).samples.size shouldBe 60
		diagnosis(100).bitsPerSecond shouldBe 8_000_000
	}

	test("a few lost pictures are fine, many are not") {
		diagnosis(20, dropped = { if (it > 15) 3 else 0 }).verdict(atEnd = false, live = false) shouldBe PlayerVerdict.GOOD
		diagnosis(20, dropped = { it * 4 }).verdict(atEnd = false, live = false) shouldBe PlayerVerdict.SLOW_DEVICE
		// Long over
		diagnosis(40, dropped = { minOf(it, 10) * 4 }).verdict(atEnd = false, live = false) shouldBe PlayerVerdict.GOOD
		// Skipped by one jump, also right after it
		diagnosis(20, dropped = { if (it >= 15) 12 else 0 }).verdict(atEnd = false, live = false) shouldBe PlayerVerdict.GOOD
		// Another decoder starts from zero
		diagnosis(20, dropped = { if (it < 12) 90 else 0 }).verdict(atEnd = false, live = false) shouldBe PlayerVerdict.GOOD
	}

	test("the network is too slow when the video waits or what is loaded runs out") {
		diagnosis(4, waiting = true).verdict(atEnd = false, live = false) shouldBe PlayerVerdict.SLOW_NETWORK
		val runsOut = diagnosis(20, buffered = { 20 - it })
		runsOut.verdict(atEnd = false, live = false) shouldBe PlayerVerdict.SLOW_NETWORK
		runsOut.verdict(atEnd = true, live = false) shouldBe PlayerVerdict.GOOD
		runsOut.verdict(atEnd = false, live = true) shouldBe PlayerVerdict.GOOD
		// After a jump out of what was loaded, from the first second on
		(16..20).forEach { count ->
			diagnosis(count, buffered = { if (it < 15) 50 else it - 14 }).verdict(atEnd = false, live = false) shouldBe PlayerVerdict.GOOD
		}
		// After a jump it grows
		diagnosis(20, buffered = { it / 5 }).verdict(atEnd = false, live = false) shouldBe PlayerVerdict.GOOD
	}
})
