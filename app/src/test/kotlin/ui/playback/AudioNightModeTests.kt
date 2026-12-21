package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe

class AudioNightModeTests : FunSpec({
	test("bands are spread upwards and the last one ends at 20 kHz") {
		for (count in listOf(1, 3, 5, 6, 8)) {
			val cutoffs = (0 until count).map { nightModeBandCutoff(it, count) }
			cutoffs shouldBe cutoffs.sorted()
			cutoffs.last() shouldBe (20_000f plusOrMinus 1f)
			(cutoffs.first() > 150f) shouldBe true
		}
	}

	test("only the speech range is lifted") {
		nightModeSpeechGain(0f, 150f) shouldBe 0f
		nightModeSpeechGain(150f, 600f) shouldBe 3f
		nightModeSpeechGain(1_000f, 4_000f) shouldBe 3f
		nightModeSpeechGain(6_000f, 20_000f) shouldBe 0f
	}
})
