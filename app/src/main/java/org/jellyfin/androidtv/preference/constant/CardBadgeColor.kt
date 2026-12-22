package org.jellyfin.androidtv.preference.constant

import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

/**
 * Colour of one kind of badge or of the progress bar: the violet of earlier versions, the presets of the focus frame,
 * or [CUSTOM] with the hue chosen on the settings page.
 */
enum class CardBadgeColor(
	override val nameRes: Int,
	/** The colour as 0xAARRGGBB, null for [CUSTOM]. */
	val argb: Long?,
) : PreferenceEnum {
	/** Ephyro's violet, the badge and progress colour of earlier versions. */
	VIOLET(R.string.pref_card_badges_color_violet, 0xFFA78BFA),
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
