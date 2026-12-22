package org.jellyfin.androidtv.ui.composable

import androidx.compose.foundation.ExperimentalFoundationApi
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.composable.modifier.FadeBringIntoViewSpec
import org.jellyfin.androidtv.ui.composable.modifier.scrollFadeWidths

@OptIn(ExperimentalFoundationApi::class)
class ScrollFadeTests : FunSpec({
	test("only the sides where the row goes on fade") {
		scrollFadeWidths(0, 300, 60f) shouldBe (0f to 60f)
		scrollFadeWidths(150, 300, 60f) shouldBe (60f to 60f)
		scrollFadeWidths(300, 300, 60f) shouldBe (60f to 0f)
	}

	test("close to an end the fade gets narrower") {
		scrollFadeWidths(20, 300, 60f) shouldBe (60f to 60f)
		scrollFadeWidths(5, 300, 60f) shouldBe (20f to 60f)
		scrollFadeWidths(290, 300, 60f) shouldBe (60f to 40f)
	}

	test("a row that fits or is not laid out yet does not fade") {
		scrollFadeWidths(0, 0, 60f) shouldBe (0f to 0f)
		scrollFadeWidths(0, Int.MAX_VALUE, 60f) shouldBe (0f to 0f)
	}

	test("the focused item stays out of the fades") {
		val spec = FadeBringIntoViewSpec(60f)
		spec.calculateScrollDistance(offset = 100f, size = 100f, containerSize = 500f) shouldBe 0f
		spec.calculateScrollDistance(offset = 20f, size = 100f, containerSize = 500f) shouldBe -40f
		spec.calculateScrollDistance(offset = 380f, size = 100f, containerSize = 500f) shouldBe 40f
	}

	test("an item too wide for the space between the fades is centred") {
		FadeBringIntoViewSpec(60f).calculateScrollDistance(offset = 100f, size = 400f, containerSize = 500f) shouldBe 50f
	}
})
