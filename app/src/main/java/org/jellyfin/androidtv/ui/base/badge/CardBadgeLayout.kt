package org.jellyfin.androidtv.ui.base.badge

import org.jellyfin.androidtv.preference.constant.CardBadgePosition
import org.jellyfin.androidtv.preference.constant.CardBadgeShape
import kotlin.math.max
import kotlin.math.min

/** Share of the corner triangle's leg from the corner to the centre of its sign. */
const val CARD_BADGE_CORNER_SIGN = 0.3f

/** Shortest leg of the corner triangle, in badge heights. */
const val CARD_BADGE_CORNER_MIN_LEG = 1.5f

/**
 * The distance of the badges from the cover's edges: [space] as in earlier versions; inside rounded corners of
 * [radius] px badges with corners keep clear of the rounding (circles fit by their own form).
 */
fun cardBadgeInset(shape: CardBadgeShape, space: Float, radius: Float): Float =
	if (shape == CardBadgeShape.CIRCLE || radius <= 0f) space else max(space, radius * 0.3f + space / 2f)

/**
 * The leg of the triangle of a corner badge whose sign is [signWidth] x [signHeight] px: at least 1.5 badge heights
 * ([height]), longer when the sign would not fit inside the slanted edge with [margin] to spare.
 */
fun cardBadgeCornerLeg(height: Float, signWidth: Float, signHeight: Float, margin: Float): Float =
	max(height * CARD_BADGE_CORNER_MIN_LEG, (signWidth / 2f + signHeight / 2f + margin) / (1f - 2f * CARD_BADGE_CORNER_SIGN))

/**
 * How far a corner triangle of [leg] px is lifted above the bottom edge of a cover of [coverHeight] px to clear
 * [wanted] px (title of a focused card): as far as wanted, but never so far that it leaves the cover at the top.
 */
fun cardBadgeCornerLift(wanted: Float, coverHeight: Float, leg: Float): Float = min(wanted, max(0f, coverHeight - leg))

/**
 * Places [count] badges of [widths] x [heights] px in the corner of [position] of a cover of [coverWidth] x
 * [coverHeight] px and writes the left and top of badge i into out[2i] and out[2i+1]. The first badge sits in the
 * corner, the others next to it along the edge; when they don't fit side by side they go below (at the bottom: above)
 * each other. They keep [inset] px from the edges and [gap] px between each other.
 *
 * At the bottom [bottomReserved] px (progress bar, title of a focused card) stay free as far as the cover is tall
 * enough: on a flat cover (thumb or banner with a title) the badges rather cover part of the title than leave the
 * cover at the top. [lead] > 0 keeps a square of that many px free in the corner for a corner triangle, [leadLift] px
 * above the bottom edge when at the bottom (limited like [cardBadgeCornerLift]). Nothing is allocated, so it runs
 * while drawing.
 */
@Suppress("LongParameterList")
fun placeCardBadges(
	position: CardBadgePosition,
	coverWidth: Float,
	coverHeight: Float,
	inset: Float,
	gap: Float,
	bottomReserved: Float,
	lead: Float,
	leadLift: Float,
	widths: FloatArray,
	heights: FloatArray,
	count: Int,
	out: FloatArray,
) {
	val wanted = if (position.top) 0f else bottomReserved
	val lift = if (position.top) 0f else cardBadgeCornerLift(leadLift, coverHeight, lead)
	val rowStart = if (lead > 0f) lead + gap else inset
	var rowWidth = rowStart + inset
	var rowHeight = 0f
	var columnHeight = 0f
	for (i in 0 until count) {
		rowWidth += widths[i] + if (i > 0) gap else 0f
		rowHeight = max(rowHeight, heights[i])
		columnHeight += heights[i] + if (i > 0) gap else 0f
	}

	// Distance of each badge from the side edge (dx) and from the top or bottom edge (dy)
	if (rowWidth <= coverWidth || count <= 1) {
		val reserve = min(wanted, max(0f, coverHeight - 2f * inset - rowHeight))
		var along = rowStart
		for (i in 0 until count) {
			out[i * 2] = along
			out[i * 2 + 1] = reserve + inset
			along += widths[i] + gap
		}
	} else {
		val reserve = min(wanted, max(0f, coverHeight - 2f * inset - columnHeight))
		var along = if (lead > 0f) max(reserve + inset, lift + lead + gap) else reserve + inset
		for (i in 0 until count) {
			out[i * 2] = inset
			out[i * 2 + 1] = along
			along += heights[i] + gap
		}
	}

	for (i in 0 until count) {
		val dx = out[i * 2]
		val dy = out[i * 2 + 1]
		out[i * 2] = if (position.end) coverWidth - dx - widths[i] else dx
		out[i * 2 + 1] = if (position.top) dy else coverHeight - dy - heights[i]
	}
}
