package org.jellyfin.androidtv.integration.dream

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.floats.shouldBeBetween
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.integration.dream.composable.driftPosition

class BurnInDriftTests : FunSpec({
	test("goes to the end of the range and back at a steady pace") {
		driftPosition(0, 1000, 0f) shouldBe (0f plusOrMinus 0.001f)
		driftPosition(500, 1000, 0f) shouldBe (0.5f plusOrMinus 0.001f)
		driftPosition(1000, 1000, 0f) shouldBe (1f plusOrMinus 0.001f)
		driftPosition(1500, 1000, 0f) shouldBe (0.5f plusOrMinus 0.001f)
		driftPosition(2000, 1000, 0f) shouldBe (0f plusOrMinus 0.001f)
	}

	test("begins at the start position and stays in the range, also after days") {
		driftPosition(0, 1000, 0.3f) shouldBe (0.3f plusOrMinus 0.001f)
		driftPosition(0, 1000, 1.7f) shouldBe (0.3f plusOrMinus 0.001f)
		for (time in listOf(1L, 999L, 1_234_567L, 5L * 24 * 60 * 60 * 1000)) {
			driftPosition(time, 85_000, 1.9f).shouldBeBetween(0f, 1f, 0.001f)
		}
	}
})
