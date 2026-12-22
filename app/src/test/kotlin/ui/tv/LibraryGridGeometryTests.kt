package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.constant.PosterSize
import org.jellyfin.androidtv.ui.tv.library.LibraryGridGeometryCalculator
import org.jellyfin.androidtv.ui.tv.library.letterRailCell
import org.jellyfin.androidtv.ui.tv.library.withRail
import org.jellyfin.androidtv.util.ImageHelper

/**
 * Expected values worked out by hand with the formulas of the leanback library grid (BrowseGridFragment
 * setAutoCardGridValues) for a 1080p TV at density 2: 960 x 540 dp, so the grid gets 960 dp width (1920 px) and
 * round(540 - 146.6) = 393 dp height. Focus zoom 1.15 (growth 0.15), cover spacing 8 dp unless a test says otherwise.
 * Vertical grids reckon with 960 - 40 (letter bar) - 2 * 48 (side margins) = 824 dp.
 */
class LibraryGridGeometryTests : FunSpec({
	fun calculate(
		vertical: Boolean,
		lines: Int,
		scale: Int = 100,
		imageType: ImageType = ImageType.POSTER,
		square: Boolean = false,
		gap: Int = 8,
		railVisible: Boolean = true,
	) = LibraryGridGeometryCalculator.calculate(
		vertical = vertical,
		lines = lines,
		posterScale = scale,
		imageType = imageType,
		squarePosters = square,
		gapDp = gap,
		focusScale = 1.15,
		gridWidthDp = 960,
		gridHeightDp = 393,
		gridWidthPx = 1920,
		density = 2f,
		railVisible = railVisible,
	)

	test("vertical grid with 11 poster columns fills the width without overflowing") {
		val geometry = calculate(vertical = true, lines = 11)
		geometry.lines shouldBe 11
		// (824 - 10 * 8) / 11.15 = 66.73 dp wide, / (2/3) = 100.09 -> 100 dp high
		geometry.cardHeightDp shouldBe 100
		// 1920 - 80 rail - (11 cards of ceil(100 * 2/3 * 2) + 1 = 135 px + 10 gaps of 16 px) = 195 px left for both sides
		geometry.paddingStartPx shouldBe 97
		geometry.paddingEndPx shouldBe 98
		// 100 dp * 0.15 / 2 is just below 7.5 in floating point, as in the leanback grid: 7 + 12
		geometry.paddingTopDp shouldBe 19
		geometry.railVisible shouldBe true
		geometry.columnSpacingExtraPx shouldBe 0
	}

	test("a larger fine adjustment fits fewer, larger columns") {
		val geometry = calculate(vertical = true, lines = 11, scale = 150)
		geometry.lines shouldBe 7
		geometry.cardHeightDp shouldBe 150
	}

	test("horizontal grid with 3 rows is centred in the height") {
		val geometry = calculate(vertical = false, lines = 3)
		geometry.lines shouldBe 3
		// (393 - 2 * 8) / 3.15 = 119.68 -> 119; (393 - (3 * 119 + 2 * 8)) / 2 = 10
		geometry.cardHeightDp shouldBe 119
		geometry.paddingTopDp shouldBe 10
		// Horizontal grids have no side padding of their own: the screen starts them below the title (50 sp) and ends
		// them at the clock's margin (40 sp), as the leanback grid did (createGrid)
		geometry.paddingStartPx shouldBe 0
		geometry.paddingEndPx shouldBe 0
	}

	test("a single row stays one horizontal row with the size of five columns") {
		val geometry = calculate(vertical = false, lines = 1)
		geometry.vertical shouldBe false
		geometry.lines shouldBe 1
		// Five columns in 960 - 96 dp (no letter bar space horizontally): (864 - 32) / 5.15 = 161.55 / (2/3) = 242.3
		geometry.cardHeightDp shouldBe 242
		// (393 - 242) / 2
		geometry.paddingTopDp shouldBe 75
	}

	test("size steps give the leanback counts") {
		LibraryGridGeometryCalculator.defaultColumns(PosterSize.MED, ImageType.POSTER) shouldBe 11
		LibraryGridGeometryCalculator.defaultColumns(PosterSize.SMALLEST, ImageType.BANNER) shouldBe 6
		LibraryGridGeometryCalculator.defaultColumns(PosterSize.SMALLEST, ImageType.POSTER) shouldBe 15
		LibraryGridGeometryCalculator.defaultColumns(PosterSize.LARGE, ImageType.THUMB) shouldBe 5
		LibraryGridGeometryCalculator.defaultRows(PosterSize.X_LARGE, ImageType.THUMB) shouldBe 2
		LibraryGridGeometryCalculator.defaultRows(PosterSize.MED, ImageType.POSTER) shouldBe 3
		LibraryGridGeometryCalculator.defaultRows(PosterSize.SMALLEST, ImageType.BANNER) shouldBe 13
	}

	context("horizontal grid with a fine adjustment") {
		test("150 % gets cards of exactly that size and as many rows as fit") {
			// base = (393 - 16) / 3.15 = 119.68, * 1.5 = 179.52; rows = floor((393 + 8 - 179.52 * 0.15) / 187.52) = 1;
			// min(179.52, 393 / 1.15) = 179.52 -> 179 dp, centred: (393 - 179) / 2 = 107
			val geometry = calculate(vertical = false, lines = 3, scale = 150)
			geometry.lines shouldBe 1
			geometry.cardHeightDp shouldBe 179
			geometry.paddingTopDp shouldBe 107
		}

		test("80 % keeps three rows of smaller cards with the rest as margin") {
			// 119.68 * 0.8 = 95.75; rows = floor((401 - 14.36) / 103.75) = 3; card 95 dp; (393 - (285 + 16)) / 2 = 46
			val geometry = calculate(vertical = false, lines = 3, scale = 80)
			geometry.lines shouldBe 3
			geometry.cardHeightDp shouldBe 95
			geometry.paddingTopDp shouldBe 46
		}
	}

	context("a stored fine adjustment outside 50–200 % is clamped") {
		test("30 % counts as 50 %") {
			// 66.73 * 0.5 = 33.36 dp wide; columns = floor((824 + 8 - 33.36 * 0.15) / 41.36) = 19; height floor(50.04) = 50
			val geometry = calculate(vertical = true, lines = 11, scale = 30)
			geometry.lines shouldBe 19
			geometry.cardHeightDp shouldBe 50
			geometry shouldBe calculate(vertical = true, lines = 11, scale = 50)
		}

		test("300 % counts as 200 %") {
			// 66.73 * 2 = 133.45 dp wide; columns = floor((832 - 20.02) / 141.45) = 5; height floor(200.18) = 200
			val geometry = calculate(vertical = true, lines = 11, scale = 300)
			geometry.lines shouldBe 5
			geometry.cardHeightDp shouldBe 200
			geometry shouldBe calculate(vertical = true, lines = 11, scale = 200)
		}
	}

	context("card shapes") {
		test("square posters in music are as high as wide") {
			// 66.73 dp wide -> 66 dp high; card ceil(66 * 2) + 1 = 133 px; 1920 - 80 - (1463 + 160) = 217 px
			val geometry = calculate(vertical = true, lines = 11, square = true)
			geometry.cardHeightDp shouldBe 66
			geometry.aspectRatio shouldBe 1.0
			geometry.paddingStartPx shouldBe 108
			geometry.paddingEndPx shouldBe 109
			// round(66 * 0.15 / 2 = 4.95) + 12
			geometry.paddingTopDp shouldBe 17
		}

		test("posters are 2:3 unless square") {
			calculate(vertical = true, lines = 11).aspectRatio shouldBe ImageHelper.ASPECT_RATIO_2_3
		}

		test("thumbs are 16:9 in a horizontal grid") {
			// (393 - 4 * 8) / 5.15 = 70.10 -> 70; (393 - (350 + 32)) / 2 = 5
			val geometry = calculate(vertical = false, lines = 5, imageType = ImageType.THUMB)
			geometry.lines shouldBe 5
			geometry.cardHeightDp shouldBe 70
			geometry.paddingTopDp shouldBe 5
			geometry.aspectRatio shouldBe (16.0 / 9.0 plusOrMinus 1e-9)
		}

		test("banners keep their own shape in a vertical grid") {
			// (824 - 24) / 4.15 = 192.77 dp wide / 5.405 = 35.66 -> 35 dp; card ceil(35 * 5.405 * 2) + 1 = 380 px;
			// 1920 - 80 - (1520 + 48) = 272 px; round(35 * 0.075 = 2.625) + 12 = 15
			val geometry = calculate(vertical = true, lines = 4, imageType = ImageType.BANNER)
			geometry.lines shouldBe 4
			geometry.cardHeightDp shouldBe 35
			geometry.paddingStartPx shouldBe 136
			geometry.paddingEndPx shouldBe 136
			geometry.paddingTopDp shouldBe 15
			geometry.aspectRatio shouldBe ImageHelper.ASPECT_RATIO_BANNER
		}
	}

	context("cover spacing") {
		test("no spacing gives larger cards") {
			// Vertical: 824 / 11.15 = 73.90 -> 110 dp high; card 148 px; 1920 - 80 - 1628 = 212 px
			val vertical = calculate(vertical = true, lines = 11, gap = 0)
			vertical.cardHeightDp shouldBe 110
			vertical.gapDp shouldBe 0
			vertical.paddingStartPx shouldBe 106
			vertical.paddingEndPx shouldBe 106
			// Horizontal: 393 / 3.15 = 124.76 -> 124; (393 - 372) / 2 = 10
			val horizontal = calculate(vertical = false, lines = 3, gap = 0)
			horizontal.cardHeightDp shouldBe 124
			horizontal.paddingTopDp shouldBe 10
		}

		test("16 dp spacing gives smaller cards") {
			// Vertical: (824 - 160) / 11.15 = 59.55 -> 89 dp high; card 120 px; 1920 - 80 - (1320 + 320) = 200 px
			val vertical = calculate(vertical = true, lines = 11, gap = 16)
			vertical.cardHeightDp shouldBe 89
			vertical.gapDp shouldBe 16
			vertical.paddingStartPx shouldBe 100
			vertical.paddingEndPx shouldBe 100
			// Horizontal: (393 - 32) / 3.15 = 114.60 -> 114; (393 - (342 + 32)) / 2 = 9
			val horizontal = calculate(vertical = false, lines = 3, gap = 16)
			horizontal.cardHeightDp shouldBe 114
			horizontal.paddingTopDp shouldBe 9
		}

		test("a negative spacing counts as none") {
			calculate(vertical = true, lines = 11, gap = -4) shouldBe calculate(vertical = true, lines = 11, gap = 0)
		}
	}

	context("interface size") {
		test("80 % shows more lines, 120 % fewer, as UiScale.scaleCount") {
			// round(11 * 100 / 80 = 13.75) = 14, round(11 * 100 / 120 = 9.17) = 9
			LibraryGridGeometryCalculator.scaledCount(11, 80) shouldBe 14
			LibraryGridGeometryCalculator.scaledCount(11, 120) shouldBe 9
			LibraryGridGeometryCalculator.scaledCount(11, 100) shouldBe 11
			// round(3 * 100 / 80 = 3.75) = 4, round(3 * 100 / 120 = 2.5) = 3 (half rounds up)
			LibraryGridGeometryCalculator.scaledCount(3, 80) shouldBe 4
			LibraryGridGeometryCalculator.scaledCount(3, 120) shouldBe 3
			// Never fewer than one
			LibraryGridGeometryCalculator.scaledCount(1, 120) shouldBe 1
			// Smallest posters at 80 %: round(15 * 1.25 = 18.75) = 19 columns
			LibraryGridGeometryCalculator.scaledCount(15, 80) shouldBe 19
		}

		test("the scaled count gives the grid") {
			// 14 columns: (824 - 104) / 14.15 = 50.88 -> 76 dp high, card 103 px; 1920 - 80 - (1442 + 208) = 190 px
			val small = calculate(vertical = true, lines = LibraryGridGeometryCalculator.scaledCount(11, 80))
			small.lines shouldBe 14
			small.cardHeightDp shouldBe 76
			small.paddingStartPx shouldBe 95
			small.paddingEndPx shouldBe 95
			// 9 columns: (824 - 64) / 9.15 = 83.06 -> 124 dp high, card 167 px; 1920 - 80 - (1503 + 128) = 209 px
			val large = calculate(vertical = true, lines = LibraryGridGeometryCalculator.scaledCount(11, 120))
			large.lines shouldBe 9
			large.cardHeightDp shouldBe 124
			large.paddingStartPx shouldBe 104
			large.paddingEndPx shouldBe 105
			// 4 rows: (393 - 24) / 4.15 = 88.92 -> 88; (393 - (352 + 24)) / 2 = 8
			val rows = calculate(vertical = false, lines = LibraryGridGeometryCalculator.scaledCount(3, 80))
			rows.lines shouldBe 4
			rows.cardHeightDp shouldBe 88
			rows.paddingTopDp shouldBe 8
		}
	}

	context("vertical grid without letter bar") {
		test("columns and card size stay, the bar's space is shared out evenly") {
			val withBar = calculate(vertical = true, lines = 11)
			val without = calculate(vertical = true, lines = 11, railVisible = false)
			without.lines shouldBe withBar.lines
			without.cardHeightDp shouldBe withBar.cardHeightDp
			without.railVisible shouldBe false
			// Leanback: marginEnd 0, so each of the 11 columns got 80 / 11 = 7 px more, the card in its middle
			without.columnSpacingExtraPx shouldBe 7
			// 97 + 7 / 2 on the left; 98 + 80 - 10 * 7 - 3 on the right
			without.paddingStartPx shouldBe 100
			without.paddingEndPx shouldBe 105
			// Still exactly the screen's width: 11 cards of 135 px and 10 gaps of 16 + 7 px
			(without.paddingStartPx + without.paddingEndPx + 11 * 135 + 10 * (16 + 7)) shouldBe 1920
		}

		test("showing and hiding the bar again gives the same grid") {
			val withBar = calculate(vertical = true, lines = 11)
			withBar.withRail(false, 2f).withRail(true, 2f) shouldBe withBar
			withBar.withRail(true, 2f) shouldBe withBar
			calculate(vertical = true, lines = 11, railVisible = false) shouldBe withBar.withRail(false, 2f)
		}

		test("a horizontal grid only notes it") {
			val horizontal = calculate(vertical = false, lines = 3)
			val without = horizontal.withRail(false, 2f)
			without shouldBe horizontal.copy(railVisible = false)
			calculate(vertical = false, lines = 3, railVisible = false) shouldBe without
		}
	}

	context("letter bar") {
		test("letters keep 14 dp while all 27 fit") {
			letterRailCell(27 * 14f) shouldBe 14f
			letterRailCell(600f) shouldBe 14f
		}

		test("letters shrink when the interface is larger, but not below 8 dp") {
			letterRailCell(300f) shouldBe (300f / 27 plusOrMinus 1e-4f)
			letterRailCell(27 * 8f) shouldBe 8f
			letterRailCell(100f) shouldBe 8f
			letterRailCell(-20f) shouldBe 8f
		}
	}
})
