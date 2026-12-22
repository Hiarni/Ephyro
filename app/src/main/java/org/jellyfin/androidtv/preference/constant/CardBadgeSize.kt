package org.jellyfin.androidtv.preference.constant

import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

/** Size of the badges on a cover of usual size; very small and very large covers scale it a little. */
enum class CardBadgeSize(
	override val nameRes: Int,
	/** Height of a badge in dp. */
	val heightDp: Float,
	/** Size of the number in sp. */
	val textSp: Float,
) : PreferenceEnum {
	SMALL(R.string.pref_card_badges_size_small, 18f, 9f),

	/** The size of earlier versions (default). */
	MEDIUM(R.string.pref_card_badges_size_medium, 24f, 11f),
	LARGE(R.string.pref_card_badges_size_large, 30f, 13f),
}
