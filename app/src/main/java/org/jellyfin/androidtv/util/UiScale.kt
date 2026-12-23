package org.jellyfin.androidtv.util

import android.content.Context
import android.content.res.Configuration
import org.jellyfin.androidtv.preference.UserPreferences
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Scales the whole interface by changing the screen density of an activity. Text, icons, spacing and cards are
 * laid out again at the new size instead of being stretched, so everything stays sharp.
 */
object UiScale {
	/** The size everything is designed for, not the one the app comes with ([UserPreferences.uiScalePercent]). */
	const val DEFAULT = 100

	/** How far pixels and dp may be apart from rounding alone, see [windowPx]. */
	private const val ROUNDING = 0.02f

	@Suppress("MagicNumber")
	val options = (50..120 step 5).toList()

	/**
	 * The chosen size in percent.
	 */
	@JvmStatic
	fun current(context: Context): Int = context.defaultSharedPreferences
		.getInt(UserPreferences.uiScalePercent.key, UserPreferences.uiScalePercent.defaultValue)
		.coerceIn(options.first(), options.last())

	/**
	 * Scales a number of grid columns or rows that was chosen for 100 %, so cards keep their size relative to the
	 * rest of the interface: a larger interface shows fewer and larger cards.
	 */
	@JvmStatic
	fun scaleCount(context: Context, count: Int): Int = maxOf(1, (count * DEFAULT.toDouble() / current(context)).roundToInt())

	fun wrap(base: Context): Context {
		val percent = current(base)
		if (percent == DEFAULT) return base

		val factor = percent / 100f
		val config = Configuration(base.resources.configuration)
		config.densityDpi = (config.densityDpi * factor).roundToInt()
		// The screen keeps its pixels, so it holds fewer (larger) or more (smaller) density independent pixels
		config.screenWidthDp = (config.screenWidthDp / factor).roundToInt()
		config.screenHeightDp = (config.screenHeightDp / factor).roundToInt()
		config.smallestScreenWidthDp = (config.smallestScreenWidthDp / factor).roundToInt()
		return base.createConfigurationContext(config)
	}

	/**
	 * Width of the window of an activity in pixels, also at another interface size. Not from the display metrics alone:
	 * Android 7 works their pixels out from the scaled width in dp and the density without the scaling, 2560 instead of
	 * 1920 at 75 %.
	 */
	fun windowWidthPx(context: Context): Int = with(context.resources) {
		windowPx(displayMetrics.widthPixels, configuration.screenWidthDp, displayMetrics.density, current(context))
	}

	/** Height of the window of an activity in pixels, see [windowWidthPx]. */
	fun windowHeightPx(context: Context): Int = with(context.resources) {
		windowPx(displayMetrics.heightPixels, configuration.screenHeightDp, displayMetrics.density, current(context))
	}

	/**
	 * The [reported] pixels when they fit [dp] at [density], else without the interface size of [percent] they contain.
	 * Rounding of dp and density makes up to one percent, the smallest step of the interface size five.
	 */
	internal fun windowPx(reported: Int, dp: Int, density: Float, percent: Int): Int {
		if (dp <= 0) return reported
		val expected = dp * density
		return if (abs(reported - expected) <= expected * ROUNDING) reported else (reported * percent / 100f).roundToInt()
	}
}
