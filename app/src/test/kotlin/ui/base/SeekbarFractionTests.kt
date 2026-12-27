package org.jellyfin.androidtv.ui.base

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

class SeekbarFractionTests : FunSpec({
	test("without a duration the bar is empty, past the end it is full") {
		seekbarFraction(10.minutes, Duration.ZERO) shouldBe 0f
		seekbarFraction(10.minutes, 40.minutes) shouldBe 0.25f
		seekbarFraction(41.minutes, 40.minutes) shouldBe 1f
	}
})
