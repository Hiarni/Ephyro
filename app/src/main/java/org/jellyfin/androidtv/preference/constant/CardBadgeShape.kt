package org.jellyfin.androidtv.preference.constant

import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

/** Form of the badges on the covers (number of unwatched episodes, watched mark, favourite heart). */
enum class CardBadgeShape(
	override val nameRes: Int,
	val descriptionRes: Int,
) : PreferenceEnum {
	/** Dark, see-through ground with a fine edge in the badge colour (default). */
	GLASS(R.string.pref_card_badges_shape_glass, R.string.pref_card_badges_shape_glass_description),

	/** The filled circle of earlier versions, wider for numbers with more digits. */
	CIRCLE(R.string.pref_card_badges_shape_circle, R.string.pref_card_badges_shape_circle_description),

	/** A filled capsule that grows with the number. */
	PILL(R.string.pref_card_badges_shape_pill, R.string.pref_card_badges_shape_pill_description),

	/** A filled square with slightly rounded corners. */
	SQUARE(R.string.pref_card_badges_shape_square, R.string.pref_card_badges_shape_square_description),

	/** A triangle in the corner of the cover, following its edge, the sign inside. */
	CORNER(R.string.pref_card_badges_shape_corner, R.string.pref_card_badges_shape_corner_description),
}
