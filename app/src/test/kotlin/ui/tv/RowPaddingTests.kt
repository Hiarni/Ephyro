package org.jellyfin.androidtv.ui.tv.rows

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.floats.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.tv.card.CardModel

class RowPaddingTests : FunSpec({
	fun card(height: Float) = CardModel(
		key = "$height", itemId = null, title = null, subtitle = null, imageUrl = null, blurHash = null,
		widthDp = 100f, heightDp = height, iconRes = 0, preview = true,
	)

	test("the usual cards keep the usual room") {
		rowPadding(listOf(card(145f), card(130f)), 1.15f) shouldBe (8f to 8f)
		rowPadding(listOf(card(230f)), 1f) shouldBe (8f to 8f)
		rowPadding(emptyList(), 1.25f) shouldBe (8f to 8f)
	}

	test("large cards and a strong zoom get as much as the tallest card grows") {
		rowPadding(listOf(card(100f), card(230f)), 1.15f).first shouldBeGreaterThan 11f
		rowPadding(listOf(card(150f)), 1.25f).first shouldBeGreaterThan 14f
		rowPadding(listOf(card(150f)), 1.25f).second shouldBeGreaterThan 16f
	}

	test("a card in the middle of its row has as much on both sides") {
		// 960 wide, the row starts at 56: a card of 160 sits at 400, 344 after the start
		middleOffset(960f, 56f, 160f) shouldBe -344f
		// One wider than the screen starts before it
		middleOffset(960f, 56f, 1000f) shouldBe 76f
	}
})
