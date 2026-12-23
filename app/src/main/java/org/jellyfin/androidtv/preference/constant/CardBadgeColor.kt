package org.jellyfin.androidtv.preference.constant

import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

/**
 * Colour of one kind of badge or of the progress bar: the accent of the app theme, the presets of the focus frame,
 * or [CUSTOM] with the hue chosen on the settings page.
 */
enum class CardBadgeColor(
	override val nameRes: Int,
	/** The colour as 0xAARRGGBB, null for [VIOLET] and [CUSTOM]. */
	val argb: Long?,
) : PreferenceEnum {
	/** The accent of the app theme, Ephyro's violet by default. Keeps its name, it is stored. */
	VIOLET(R.string.pref_color_scheme, null),
	MOON_WHITE(FocusFrameColor.MOON_WHITE),
	LAVENDER(FocusFrameColor.LAVENDER),
	SEA_BLUE(FocusFrameColor.SEA_BLUE),
	TURQUOISE(FocusFrameColor.TURQUOISE),
	GOLD(FocusFrameColor.GOLD),
	ROSE(FocusFrameColor.ROSE),
	CORAL(FocusFrameColor.CORAL),
	LIME(FocusFrameColor.LIME),
	CUSTOM(FocusFrameColor.CUSTOM);

	/** The same name and colour as the focus frame's preset. */
	constructor(preset: FocusFrameColor) : this(preset.nameRes, preset.argb)
}
