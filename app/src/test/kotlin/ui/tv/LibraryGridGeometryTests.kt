package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.ui.tv.library.LibraryGridGeometryCalculator

/** Expected values worked out by hand with the formulas of the leanback library grid (1080p TV, density 2). */
class LibraryGridGeometryTests : FunSpec({
	fun calculate(vertical: Boolean, lines: Int, scale: Int = 100) = LibraryGridGeometryCalculator.calculate(
		vertical = vertical,
		lines = lines,
		posterScale = scale,
		imageType = ImageType.POSTER,
		squarePosters = false,
		gapDp = 8,
		focusScale = 1.15,
		gridWidthDp = 960,
		gridHeightDp = 393,
		gridWidthPx = 1920,
		density = 2f,
	)

	test("vertical grid with 11 poster columns fills the width without overflowing") {
		val geometry = calculate(vertical = true, lines = 11)
		geometry.lines shouldBe 11
		geometry.cardHeightDp shouldBe 100
		// 1920 - 80 rail - (11 cards of 135 px + 10 gaps of 16 px) = 195 px left for both sides
		geometry.paddingStartPx shouldBe 97
		geometry.paddingEndPx shouldBe 98
		// 100 dp * 0.15 / 2 is just below 7.5 in floating point, as in the leanback grid: 7 + 12
		geometry.paddingTopDp shouldBe 19
	}

	test("a larger fine adjustment fits fewer, larger columns") {
		val geometry = calculate(vertical = true, lines = 11, scale = 150)
		geometry.lines shouldBe 7
		geometry.cardHeightDp shouldBe 150
	}

	test("horizontal grid with 3 rows is centred in the height") {
		val geometry = calculate(vertical = false, lines = 3)
		geometry.lines shouldBe 3
		geometry.cardHeightDp shouldBe 119
		geometry.paddingTopDp shouldBe 10
	}

	test("a single row stays one horizontal row with the size of five columns") {
		val geometry = calculate(vertical = false, lines = 1)
		geometry.vertical shouldBe false
		geometry.lines shouldBe 1
		geometry.cardHeightDp shouldBe 242
	}

	test("size steps give the leanback counts") {
		LibraryGridGeometryCalculator.defaultColumns(org.jellyfin.androidtv.constant.PosterSize.MED, ImageType.POSTER) shouldBe 11
		LibraryGridGeometryCalculator.defaultColumns(org.jellyfin.androidtv.constant.PosterSize.SMALLEST, ImageType.BANNER) shouldBe 6
		LibraryGridGeometryCalculator.defaultRows(org.jellyfin.androidtv.constant.PosterSize.X_LARGE, ImageType.THUMB) shouldBe 2
	}
})
