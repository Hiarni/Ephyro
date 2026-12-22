package org.jellyfin.androidtv.preference.constant

import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

/** The smallest number of unwatched episodes that shows a number on the cover. */
enum class CardBadgeCountFrom(
	override val nameRes: Int,
	val minimum: Int,
) : PreferenceEnum {
	/** Every unwatched episode counts, as in earlier versions (default). */
	ONE(R.string.pref_card_badges_count_from_one, 1),
	TWO(R.string.pref_card_badges_count_from_two, 2),
	TEN(R.string.pref_card_badges_count_from_ten, 10),
}
