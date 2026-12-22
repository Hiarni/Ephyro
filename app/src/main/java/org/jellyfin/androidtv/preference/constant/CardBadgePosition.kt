package org.jellyfin.androidtv.preference.constant

import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

/** Corner of the cover the badges sit in; at the bottom they stay above the progress bar and the title. */
enum class CardBadgePosition(
	override val nameRes: Int,
	val top: Boolean,
	val end: Boolean,
) : PreferenceEnum {
	/** Top right, as in earlier versions (default). */
	TOP_END(R.string.pref_card_badges_position_top_end, top = true, end = true),
	TOP_START(R.string.pref_card_badges_position_top_start, top = true, end = false),
	BOTTOM_END(R.string.pref_card_badges_position_bottom_end, top = false, end = true),
	BOTTOM_START(R.string.pref_card_badges_position_bottom_start, top = false, end = false),
}
