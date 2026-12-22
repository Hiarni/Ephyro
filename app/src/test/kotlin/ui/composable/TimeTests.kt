package org.jellyfin.androidtv.ui.composable

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class TimeTests : FunSpec({
	test("the clock waits until the next full minute of the wall clock") {
		val minute = 60_000L
		millisUntilNextChange(1_000 * minute + 15_000, 1.minutes) shouldBe 45_000
		millisUntilNextChange(1_000 * minute + 59_999, 1.minutes) shouldBe 1
	}

	test("on a full minute the clock waits a whole one, so it doesn't spin") {
		millisUntilNextChange(1_000 * 60_000L, 1.minutes) shouldBe 60_000
		millisUntilNextChange(0, 1.minutes) shouldBe 60_000
	}

	test("other frequencies count from their own boundary") {
		millisUntilNextChange(12_300, 5.seconds) shouldBe 2_700
	}
})
