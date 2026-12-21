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
	const val DEFAULT = 100
	@Suppress("MagicNumber")
	val options = (80..120 step 5).toList()

	fun wrap(base: Context): Context {
		val percent = PreferenceManager.getDefaultSharedPreferences(base)
			.getInt(UserPreferences.uiScalePercent.key, DEFAULT)
			.coerceIn(options.first(), options.last())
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
