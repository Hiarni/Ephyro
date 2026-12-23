package org.jellyfin.androidtv.util

import android.content.Context
import android.content.res.Configuration
import androidx.preference.PreferenceManager
import org.jellyfin.androidtv.preference.UserPreferences
import kotlin.math.roundToInt

/**
 * Scales the whole interface by changing the screen density of an activity. Text, icons, spacing and cards are
 * laid out again at the new size instead of being stretched, so everything stays sharp.
 */
object UiScale {
	/** The size everything is designed for, not the one the app comes with ([UserPreferences.uiScalePercent]). */
	const val DEFAULT = 100

	@Suppress("MagicNumber")
	val options = (50..120 step 5).toList()

	/**
	 * The chosen size in percent.
	 */
	@JvmStatic
	fun current(context: Context): Int = PreferenceManager.getDefaultSharedPreferences(context)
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
}
