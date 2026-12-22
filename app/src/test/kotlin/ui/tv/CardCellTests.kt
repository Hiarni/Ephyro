package org.jellyfin.androidtv.ui.tv

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.tv.card.fitCell

class CardCellTests : FunSpec({
	test("a cover of the shape of its place stays as it is") {
		DpSize(100.dp, 150.dp).fitCell(2f / 3f) shouldBe DpSize(100.dp, 150.dp)
		DpSize(100.4.dp, 150.dp).fitCell(2f / 3f) shouldBe DpSize(100.4.dp, 150.dp)
	}

	test("a square album among thumbs keeps its size") {
		DpSize(90.dp, 90.dp).fitCell(16f / 9f) shouldBe DpSize(90.dp, 90.dp)
	}

	test("an episode among posters gets as wide as its place, in its own shape") {
		val size = DpSize((150f * 16f / 9f).dp, 150.dp).fitCell(2f / 3f)

		size.width.value shouldBe (100f plusOrMinus 0.01f)
		size.height.value shouldBe (56.25f plusOrMinus 0.01f)
	}
})
