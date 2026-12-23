package org.jellyfin.androidtv.ui.tv

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.util.DisplayMetrics
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.constant.PosterSize
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.tv.library.LETTER_RAIL_SPACE_DP
import org.jellyfin.androidtv.ui.tv.library.LibraryGridGeometryCalculator
import org.jellyfin.androidtv.ui.tv.library.withRail
import org.jellyfin.androidtv.util.UiScale
import kotlin.math.roundToInt

/** Whatever size, spacing, screen and interface size are chosen: the covers of a library must never lie over each other. */
class LibraryGridFitTests : FunSpec({
	class Screen(val widthPx: Int, val heightPx: Int, val dpi: Int)

	val screens = listOf(Screen(1280, 720, 213), Screen(1920, 1080, 320), Screen(1920, 1080, 240), Screen(3840, 2160, 640))

	/** An activity after [UiScale.wrap]; [android7]: with the pixels Android 7 reports for them. */
	fun activity(screen: Screen, percent: Int, android7: Boolean): Context {
		val factor = percent / 100f
		val baseDensity = screen.dpi / 160f
		fun scaledDp(px: Int) = ((px / baseDensity).toInt() / factor).roundToInt()
		val config = Configuration().apply {
			screenWidthDp = scaledDp(screen.widthPx)
			screenHeightDp = scaledDp(screen.heightPx)
		}
		val metrics = DisplayMetrics().apply {
			density = (screen.dpi * factor).roundToInt() / 160f
			widthPixels = if (android7) (config.screenWidthDp * baseDensity).roundToInt() else screen.widthPx
			heightPixels = if (android7) (config.screenHeightDp * baseDensity).roundToInt() else screen.heightPx
		}
		val preferences = mockk<SharedPreferences> {
			every { getInt(UserPreferences.uiScalePercent.key, any()) } returns percent
		}
		return mockk {
			every { packageName } returns "test"
			every { getSharedPreferences(any(), any()) } returns preferences
			every { resources } returns mockk {
				every { displayMetrics } returns metrics
				every { configuration } returns config
			}
		}
	}

	fun gaps(android7: Boolean): Sequence<String> = sequence {
		for (screen in screens) for (percent in UiScale.options) {
			val activity = activity(screen, percent, android7)
			val density = activity.resources.displayMetrics.density
			val widthPx = UiScale.windowWidthPx(activity)
			// Read here: a mock keeps a record of every call
			val heightPx = UiScale.windowHeightPx(activity)
			for (type in ImageType.entries) for (size in PosterSize.entries) for (scale in 50..200 step 5)
				for (gap in listOf(0, 8, 16)) for (zoom in listOf(1.0, 1.2, 1.5)) {
					val columns = LibraryGridGeometryCalculator.defaultColumns(size, type)
					val base = LibraryGridGeometryCalculator.calculate(
						vertical = true,
						lines = maxOf(1, (columns * 100.0 / percent).roundToInt()),
						posterScale = scale,
						imageType = type,
						squarePosters = false,
						gapDp = gap,
						focusScale = zoom,
						gridWidthDp = (widthPx / density).roundToInt(),
						gridHeightDp = (heightPx / density - 146.6f).roundToInt(),
						gridWidthPx = widthPx,
						density = density,
					)
					for (rail in listOf(true, false)) {
						val grid = base.withRail(rail, density)
						// As the grid lays it out on the real screen
						val railPx = if (rail) (LETTER_RAIL_SPACE_DP * density).roundToInt() else 0
						val spacing = (gap * density).roundToInt() + grid.columnSpacingExtraPx
						val cells = screen.widthPx - railPx - grid.paddingStartPx - grid.paddingEndPx - spacing * (grid.lines - 1)
						val card = grid.cardHeightDp * grid.aspectRatio * density
						// Less than a pixel of rounding can not be seen; on Android 7 the width comes from whole dp
						if (cells.toDouble() / grid.lines < card - if (android7) 1.0 else 0.5)
							yield("${screen.widthPx}@${screen.dpi} $percent % $type $size $scale % gap $gap zoom $zoom rail $rail: $grid")
					}
				}
		}
	}

	test("the covers of a vertical grid fit their columns at every size") {
		gaps(android7 = false).take(5).toList().shouldBeEmpty()
	}

	test("the covers fit their columns with the pixels Android 7 reports for a scaled interface") {
		gaps(android7 = true).take(5).toList().shouldBeEmpty()
	}

	/** Horizontal grids: rows that do not fit into the height between the chips and the footer. */
	fun rows(android7: Boolean): Sequence<String> = sequence {
		for (screen in screens) for (percent in UiScale.options) {
			val activity = activity(screen, percent, android7)
			val density = activity.resources.displayMetrics.density
			val widthPx = UiScale.windowWidthPx(activity)
			val gridHeightDp = (UiScale.windowHeightPx(activity) / density - 146.6f).roundToInt()
			// What the real screen has, in whole dp as the grid reckons
			val realDp = (screen.heightPx / density - 146.6f).roundToInt()
			for (type in ImageType.entries) for (size in PosterSize.entries) for (scale in 50..200 step 5)
				for (gap in listOf(0, 8, 16)) for (zoom in listOf(1.0, 1.2, 1.5)) for (title in listOf(0, 24)) {
					val grid = LibraryGridGeometryCalculator.calculate(
						vertical = false,
						lines = maxOf(1, (LibraryGridGeometryCalculator.defaultRows(size, type) * 100.0 / percent).roundToInt()),
						posterScale = scale,
						imageType = type,
						squarePosters = false,
						gapDp = gap,
						focusScale = zoom,
						gridWidthDp = (widthPx / density).roundToInt(),
						gridHeightDp = gridHeightDp,
						gridWidthPx = widthPx,
						density = density,
						titleDp = title,
					)
					// On Android 7 the height comes from whole dp
					val room = realDp + if (android7) 1 else 0
					if (grid.cellHeightDp * grid.lines + gap * (grid.lines - 1) > room)
						yield("${screen.widthPx}@${screen.dpi} $percent % $type $size $scale % gap $gap zoom $zoom title $title: $realDp dp, $grid")
				}
		}
	}

	test("the rows of a horizontal grid fit the height at every size") {
		rows(android7 = false).take(5).toList().shouldBeEmpty()
		rows(android7 = true).take(5).toList().shouldBeEmpty()
	}

	test("a Fire TV Stick with Android 7 at 75 % gets its real width") {
		val activity = activity(Screen(1920, 1080, 320), 75, android7 = true)
		activity.resources.displayMetrics.widthPixels shouldBe 2560
		UiScale.windowWidthPx(activity) shouldBe 1920
		UiScale.windowHeightPx(activity) shouldBe 1080
	}

	test("right pixels stay as they are, also when the dp are rounded") {
		UiScale.windowPx(reported = 1920, dp = 960, density = 2f, percent = 100) shouldBe 1920
		UiScale.windowPx(reported = 1920, dp = 1371, density = 1.4f, percent = 70) shouldBe 1920
		UiScale.windowPx(reported = 1920, dp = Configuration.SCREEN_WIDTH_DP_UNDEFINED, density = 2f, percent = 100) shouldBe 1920
	}
})
