package org.jellyfin.androidtv.preference.constant

import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

/** Colour of the focus frame: that of the app theme [SCHEME], one of the presets, or [CUSTOM] with the hue chosen on the settings page. */
enum class FocusFrameColor(
	override val nameRes: Int,
	/** The colour as 0xAARRGGBB, null for [SCHEME] and [CUSTOM]. */
	val argb: Long?,
) : PreferenceEnum {
	/** A light tone of the accent of the app theme, the default. */
	SCHEME(R.string.pref_color_scheme, null),
	MOON_WHITE(R.string.pref_focus_frame_color_moon_white, 0xFFF4F1FF),
	LAVENDER(R.string.pref_focus_frame_color_lavender, 0xFFC9B8FF),
	SEA_BLUE(R.string.pref_focus_frame_color_sea_blue, 0xFF8FB8FF),
	TURQUOISE(R.string.pref_focus_frame_color_turquoise, 0xFF7FE0D6),
	GOLD(R.string.pref_focus_frame_color_gold, 0xFFFFD98A),
	ROSE(R.string.pref_focus_frame_color_rose, 0xFFFF9EC7),
	CORAL(R.string.pref_focus_frame_color_coral, 0xFFFF8A7A),
	LIME(R.string.pref_focus_frame_color_lime, 0xFFB6F08A),
	CUSTOM(R.string.pref_focus_frame_color_custom, null),
}
