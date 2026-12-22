package org.jellyfin.androidtv.preference.constant

import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

/** How opaque the badges are drawn over the cover. */
enum class CardBadgeOpacity(
	override val nameRes: Int,
	val alpha: Float,
) : PreferenceEnum {
	/** Fully opaque (default). */
	FULL(R.string.pref_card_badges_opacity_full, 1f),
	HIGH(R.string.pref_card_badges_opacity_high, 0.85f),
	MEDIUM(R.string.pref_card_badges_opacity_medium, 0.7f),
}
