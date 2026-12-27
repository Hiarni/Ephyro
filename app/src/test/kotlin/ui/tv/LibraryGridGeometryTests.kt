package org.jellyfin.androidtv.ui.tv

import android.content.Context
import android.content.SharedPreferences
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.doubles.plusOrMinus
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.constant.PosterSize
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.FocusFrameStyle
import org.jellyfin.androidtv.ui.base.focus.focusFrameReachDp
import org.jellyfin.androidtv.ui.tv.library.LibraryGridGeometry
import org.jellyfin.androidtv.ui.tv.library.GRID_TOP_GAP_DP
import org.jellyfin.androidtv.ui.tv.library.LibraryGridGeometryCalculator
import org.jellyfin.androidtv.ui.tv.library.centreInPlace
import org.jellyfin.androidtv.ui.tv.library.glowRoomViewport
import org.jellyfin.androidtv.ui.tv.focus.ScrollPosition
import org.jellyfin.androidtv.ui.tv.library.jumpWindow
import org.jellyfin.androidtv.ui.tv.library.letterRailCell
import org.jellyfin.androidtv.ui.tv.library.startPosition
import org.jellyfin.androidtv.ui.tv.library.verticalGlowRoomDp
import org.jellyfin.androidtv.ui.tv.library.withRail
import org.jellyfin.androidtv.util.ImageHelper
import org.jellyfin.androidtv.util.UiScale
import kotlin.math.roundToInt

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
		titleDp: Int = 0,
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
		titleDp = titleDp,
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

	context("titles below the cards") {
		test("rows shrink their covers so that the titles and the zoom still fit") {
			for (lines in 1..5) for (scale in listOf(50, 100, 150)) {
				val geometry = calculate(vertical = false, lines = lines, scale = scale, titleDp = 24)
				val height = geometry.cellHeightDp * (geometry.lines + 0.15) + geometry.gapDp * (geometry.lines - 1)
				(height <= 393.5) shouldBe true
			}
		}

		test("columns keep their covers, only the lines stand further apart") {
			val plain = calculate(vertical = true, lines = 11)
			val titled = calculate(vertical = true, lines = 11, titleDp = 24)
			titled.cardHeightDp shouldBe plain.cardHeightDp
			titled.paddingStartPx shouldBe plain.paddingStartPx
			titled.cellHeightDp shouldBe plain.cardHeightDp + 24
			(titled.cardsPerScreen < plain.cardsPerScreen) shouldBe true
		}
	}

	context("glow room") {
		val widest = FocusFrameStyle.entries.maxOf { focusFrameReachDp(it) }

		test("the widest glow is the halo's 16 dp, 18.4 dp at 115 %: 7 dp beyond the 12 dp above the first line") {
			widest shouldBe 16f
			verticalGlowRoomDp(1.15) shouldBe 7
			verticalGlowRoomDp(1.0) shouldBe 5
		}

		test("above the first and below the last line there is room for the zoom and the widest glow") {
			for (lines in listOf(3, 5, 7, 11, 15)) for (imageType in ImageType.entries) for (scale in listOf(50, 100, 200)) {
				val geometry = calculate(vertical = true, lines = lines, imageType = imageType, scale = scale)
				// The zoom's overhang, with the growth as the calculation has it (1.15 - 1.0, just below 0.15)
				val overhang = geometry.cardHeightDp * (1.15 - 1.0) / 2
				val room = geometry.paddingTopDp + geometry.glowRoomDp
				(room >= overhang + widest * 1.15) shouldBe true
				// The padding itself stays as it was, the cards don't move
				geometry.paddingTopDp shouldBe overhang.roundToInt() + 12
			}
		}

		test("the grid reaches up into the free space below the chip row, but not down into the footer") {
			val room = verticalGlowRoomDp(1.15)
			// At density 2: 393 dp of place are 786 px, 7 dp of room 14 px
			val viewport = glowRoomViewport(heightPx = 786, roomPx = room * 2)
			viewport.first shouldBe -14
			// The lower edge stays where it was: the status line and the counter below it stay clear of the covers
			viewport.last shouldBe 785
			// Some of the gap below the chips stays free
			(room < GRID_TOP_GAP_DP) shouldBe true
			glowRoomViewport(heightPx = 786, roomPx = 0) shouldBe (0 until 786)
		}

		test("the focused line stays in the middle of the grid's place, not of the viewport reaching above it") {
			// Viewport of 800 px of which the first 14 px lie above the place: the place's middle is at 407 px
			val distance = centreInPlace(offset = 300f, size = 200f, containerSize = 800f, startRoomPx = 14f)
			(300f + 200f / 2f - distance) shouldBe 407f
			// Without room it is the plain centring
			centreInPlace(offset = 300f, size = 200f, containerSize = 800f, startRoomPx = 0f) shouldBe 0f
		}

		test("the letter bar keeps the room, horizontal grids need none") {
			calculate(vertical = true, lines = 11, railVisible = false).glowRoomDp shouldBe 7
			calculate(vertical = false, lines = 3).glowRoomDp shouldBe 0
			calculate(vertical = false, lines = 1).glowRoomDp shouldBe 0
		}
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

	test("a single row fills the height, and every step below is smaller") {
		val geometry = calculate(vertical = false, lines = 1)
		geometry.vertical shouldBe false
		geometry.lines shouldBe 1
		// 393 / 1.15 = 341.7
		geometry.cardHeightDp shouldBe 341
		// (393 - 341) / 2
		geometry.paddingTopDp shouldBe 26
		val heights = (50..200 step 5).map { calculate(vertical = false, lines = 1, scale = it).cardHeightDp }
		heights shouldBe heights.sorted()
	}

	test("the largest covers of a vertical grid stay inside the height") {
		for (type in ImageType.entries) for (lines in 1..7) for (scale in 50..200 step 10) for (title in listOf(0, 24)) {
			val geometry = calculate(vertical = true, lines = lines, scale = scale, imageType = type, titleDp = title)
			(geometry.cellHeightDp * 1.15 + 12 <= 393.5) shouldBe true
		}
		// (393 - 12) / 1.15 = 331.3 dp high, 220.9 wide: three of them in 824 dp
		val geometry = calculate(vertical = true, lines = 5, scale = 200)
		geometry.cardHeightDp shouldBe 331
		geometry.lines shouldBe 3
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

	/**
	 * The interface size changes the density (UiScale.wrap), the 1080p screen keeps its 1920 x 1080 px: at 120 % it has
	 * density 2.4 and 800 x 450 dp, the grid round(450 - 146.6) = 303 dp; at 80 % density 1.6 and 1200 x 675 dp, the grid
	 * round(675 - 146.6) = 528 dp. The lines come from UiScale.scaleCount, as in TvLibraryPage.calculateGeometry.
	 */
	context("interface size") {
		fun scaleCount(percent: Int, count: Int): Int {
			val preferences = mockk<SharedPreferences> {
				every { getInt(UserPreferences.uiScalePercent.key, any()) } returns percent
			}
			val context = mockk<Context> {
				every { packageName } returns "org.jellyfin.androidtv"
				every { getSharedPreferences(any(), any()) } returns preferences
			}
			return UiScale.scaleCount(context, count)
		}

		fun scaled(percent: Int, vertical: Boolean, lines: Int): LibraryGridGeometry {
			val density = percent / 50f
			return LibraryGridGeometryCalculator.calculate(
				vertical = vertical,
				lines = scaleCount(percent, lines),
				posterScale = 100,
				imageType = ImageType.POSTER,
				squarePosters = false,
				gapDp = 8,
				focusScale = 1.15,
				gridWidthDp = (1920 / density).roundToInt(),
				gridHeightDp = (1080 / density - 146.6f).roundToInt(),
				gridWidthPx = 1920,
				density = density,
			)
		}

		test("80 % shows more lines, 120 % fewer") {
			// round(11 * 100 / 80 = 13.75) = 14, round(11 * 100 / 120 = 9.17) = 9
			scaleCount(80, 11) shouldBe 14
			scaleCount(120, 11) shouldBe 9
			scaleCount(100, 11) shouldBe 11
			// round(3 * 100 / 80 = 3.75) = 4, round(3 * 100 / 120 = 2.5) = 3 (half rounds up)
			scaleCount(80, 3) shouldBe 4
			scaleCount(120, 3) shouldBe 3
			// Never fewer than one
			scaleCount(120, 1) shouldBe 1
			// Smallest posters at 80 %: round(15 * 1.25 = 18.75) = 19 columns
			scaleCount(80, 15) shouldBe 19
		}

		test("120 %: 9 columns on 800 dp at density 2.4") {
			// 800 - 40 - 96 = 664 dp: (664 - 64) / 9.15 = 65.57 dp wide -> 98 dp high; card ceil(65.33 * 2.4) + 1 = 158 px,
			// gap 19 px, letter bar 96 px: 1920 - 96 - (1422 + 152) = 250 px for both sides
			val geometry = scaled(120, vertical = true, lines = 11)
			geometry.lines shouldBe 9
			geometry.cardHeightDp shouldBe 98
			geometry.paddingStartPx shouldBe 125
			geometry.paddingEndPx shouldBe 125
			// round(98 * 0.15 / 2 = 7.35) + 12
			geometry.paddingTopDp shouldBe 19
		}

		test("80 %: 14 columns on 1200 dp at density 1.6") {
			// 1200 - 40 - 96 = 1064 dp: (1064 - 104) / 14.15 = 67.84 dp wide -> 101 dp high; card ceil(67.33 * 1.6) + 1 =
			// 109 px, gap 13 px, letter bar 64 px: 1920 - 64 - (1526 + 169) = 161 px for both sides
			val geometry = scaled(80, vertical = true, lines = 11)
			geometry.lines shouldBe 14
			geometry.cardHeightDp shouldBe 101
			geometry.paddingStartPx shouldBe 80
			geometry.paddingEndPx shouldBe 81
			// round(101 * 0.15 / 2 = 7.58) + 12
			geometry.paddingTopDp shouldBe 20
		}

		test("horizontal grids get their rows in the scaled height") {
			// 80 %: 4 rows in 528 dp: (528 - 24) / 4.15 = 121.45 -> 121; (528 - (484 + 24)) / 2 = 10
			val small = scaled(80, vertical = false, lines = 3)
			small.lines shouldBe 4
			small.cardHeightDp shouldBe 121
			small.paddingTopDp shouldBe 10
			// 120 %: 3 rows in 303 dp: (303 - 16) / 3.15 = 91.11 -> 91; (303 - (273 + 16)) / 2 = 7
			val large = scaled(120, vertical = false, lines = 3)
			large.lines shouldBe 3
			large.cardHeightDp shouldBe 91
			large.paddingTopDp shouldBe 7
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

		test("letters shrink when the interface is larger or the alphabet longer, so that all fit") {
			letterRailCell(300f) shouldBe (300f / 27 plusOrMinus 1e-4f)
			letterRailCell(27 * 8f) shouldBe 8f
			(letterRailCell(300f, 61) * 61 <= 300.01f) shouldBe true
			letterRailCell(-20f) shouldBe 1f
		}
	}
	context("where a grid of a new shape starts (settings dialog)") {
		// 3 rows, about 12 columns on screen: 36 cards, 11 full columns in view
		val horizontal = LibraryGridGeometry(
			vertical = false, lines = 3, cardHeightDp = 119, gapDp = 8, paddingStartPx = 0, paddingEndPx = 0,
			paddingTopDp = 0, cardsPerScreen = 36,
		)

		test("the saved position stays while the remembered card is in view there") {
			horizontal.startPosition(ScrollPosition(30, 12), anchorIndex = 40, sameShape = true) shouldBe ScrollPosition(30, 12)
			horizontal.startPosition(ScrollPosition(30, 12), anchorIndex = 30, sameShape = true) shouldBe ScrollPosition(30, 12)
		}

		test("the offset of another shape is dropped") {
			horizontal.startPosition(ScrollPosition(30, 12), anchorIndex = 40, sameShape = false) shouldBe ScrollPosition(30, 0)
		}

		test("an older position far from the remembered card: the card's line comes about into the middle") {
			// 80 titles, scrolled to title 70 while the memory still holds the start (saved when the page came in)
			horizontal.startPosition(ScrollPosition(0, 0), anchorIndex = 70, sameShape = false) shouldBe ScrollPosition(54, 0)
			// Before the saved position
			horizontal.startPosition(ScrollPosition(300, 5), anchorIndex = 70, sameShape = true) shouldBe ScrollPosition(54, 0)
		}

		test("near the start the grid starts at the start") {
			horizontal.startPosition(ScrollPosition(90, 0), anchorIndex = 4, sameShape = true) shouldBe ScrollPosition(0, 0)
		}

		test("without a remembered card the saved position stays") {
			horizontal.startPosition(ScrollPosition(90, 7), anchorIndex = -1, sameShape = true) shouldBe ScrollPosition(90, 7)
		}

		test("a vertical grid of 7 columns with 4 rows on screen") {
			val vertical = horizontal.copy(vertical = true, lines = 7, cardsPerScreen = 28)
			// 3 full rows in view: rows 2-4 from item 14 on
			vertical.startPosition(ScrollPosition(14, 0), anchorIndex = 34, sameShape = true) shouldBe ScrollPosition(14, 0)
			// Row 5 is not: it comes into the middle (rows 4-6)
			vertical.startPosition(ScrollPosition(14, 0), anchorIndex = 35, sameShape = true) shouldBe ScrollPosition(28, 0)
		}
	}

	context("the covers a jump of the letter bar loads ahead") {
		// 7 columns, 3 rows on screen (2 of them in full): the target's row comes into the middle
		val vertical = LibraryGridGeometry(
			vertical = true, lines = 7, cardHeightDp = 200, gapDp = 8, paddingStartPx = 0, paddingEndPx = 0,
			paddingTopDp = 0, cardsPerScreen = 21,
		)

		test("the rows around the target, with the row above it that is in view and one more on each side") {
			// "S" at 554 in row 79 (553-559): rows 77 to 81
			vertical.jumpWindow(554) shouldBe (539 until 574)
			vertical.jumpWindow(554, count = 705) shouldBe (539 until 574)
		}

		test("at the start and the end the window moves away from the edge, where the grid can not scroll on") {
			vertical.jumpWindow(3) shouldBe (0 until 35)
			vertical.jumpWindow(9, count = 705) shouldBe (0 until 35)
			// The last row is 100 (700-704)
			vertical.jumpWindow(702, count = 705) shouldBe (672 until 707)
		}

		test("a horizontal grid of one row: the cards left and right of the target") {
			val row = vertical.copy(vertical = false, lines = 1, cardsPerScreen = 6)
			row.jumpWindow(40) shouldBe (37 until 44)
		}

		test("a horizontal grid of 3 rows and 12 columns on screen") {
			val horizontal = vertical.copy(vertical = false, lines = 3, cardsPerScreen = 36)
			// Column 20 (60-62), 11 columns in view: columns 14 to 26
			horizontal.jumpWindow(61) shouldBe (42 until 81)
		}
	}
})
