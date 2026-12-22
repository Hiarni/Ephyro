package org.jellyfin.androidtv.ui.base.focus

import org.jellyfin.androidtv.preference.constant.FocusFrameStyle
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * One band of a focus frame: a stroke along the cover's outline, moved [offset] px away from its edge (outwards when
 * positive, into the cover when negative) and [width] px wide, drawn with [alpha] of the frame colour.
 */
data class FocusFrameBand(val offset: Float, val width: Float, val alpha: Float)

/** Where a band is drawn for a cover of the given size and corner radius, in px from the cover's top left corner. */
data class FocusFrameBandRect(val left: Float, val top: Float, val width: Float, val height: Float, val radius: Float)

/**
 * The outline of [band] around a cover of [width] x [height] px with [radius] px corners: the cover's outline moved
 * outwards by the band's offset is the same rounded rectangle, larger by the offset on every side, with the radius
 * grown by it. A plain cover (radius 0) keeps sharp corners inside and gets the round corners of the distance outside,
 * so the glow lies around it as light would; at the edge itself it fits the straight sides and corners exactly.
 */
fun focusFrameBandRect(band: FocusFrameBand, width: Float, height: Float, radius: Float): FocusFrameBandRect {
	val offset = band.offset
	return FocusFrameBandRect(
		left = -offset,
		top = -offset,
		width = width + 2 * offset,
		height = height + 2 * offset,
		radius = max(radius + offset, 0f),
	)
}

// Glow bands at most this wide, so the steps of the fade can't be seen, and at most this many per fade
private const val MAX_BAND_PX = 1.5f
private const val MAX_BANDS = 24
private const val MIN_ALPHA = 0.004f

private const val LINE_WIDTH_DP = 1.5f
private const val LINE_ALPHA = 0.45f
private const val HAIRLINE_WIDTH_DP = 1f
private const val HAIRLINE_ALPHA = 0.35f
private const val MOONGLOW_REACH_DP = 9f
private const val MOONGLOW_ALPHA = 0.28f
private const val HALO_REACH_DP = 16f
private const val HALO_INNER_ALPHA = 0.16f
private const val HALO_INNER_PART = 0.3f
private const val HALO_OUTER_ALPHA = 0.14f
private const val HALO_OUTER_POWER = 1.5f
private const val INNER_GLOW_REACH_DP = 13f
private const val INNER_GLOW_ALPHA = 0.30f
private const val INNER_GLOW_OUTSIDE_DP = 5f
private const val INNER_GLOW_OUTSIDE_ALPHA = 0.15f

/** How far the frame of [style] reaches beyond the cover, in dp, before the zoom. */
fun focusFrameReachDp(style: FocusFrameStyle): Float = when (style) {
	FocusFrameStyle.MOONGLOW -> MOONGLOW_REACH_DP
	FocusFrameStyle.HALO -> HALO_REACH_DP
	FocusFrameStyle.INNER_GLOW -> INNER_GLOW_OUTSIDE_DP
	FocusFrameStyle.LINE, FocusFrameStyle.OFF -> 0f
}

/**
 * The bands of [style] for a cover of [width] x [height] px at [density]: concentric strokes that follow the cover's
 * shape, none of them overlapping, each with the alpha of its middle. A soft glow is a run of narrow bands with falling
 * alpha, which costs a few strokes instead of a blur.
 */
fun focusFrameBands(style: FocusFrameStyle, density: Float, width: Float, height: Float): List<FocusFrameBand> {
	val bands = ArrayList<FocusFrameBand>()
	when (style) {
		// The thin line of earlier versions: 1.5 dp at 45 %, just inside the cover's edge
		FocusFrameStyle.LINE -> bands.edge(LINE_WIDTH_DP * density, LINE_ALPHA)

		// A hairline at the edge and a soft shimmer around the cover that fades out
		FocusFrameStyle.MOONGLOW -> {
			bands.edge(HAIRLINE_WIDTH_DP * density, HAIRLINE_ALPHA)
			bands.fade(0f, MOONGLOW_REACH_DP * density) { t -> MOONGLOW_ALPHA * (1 - t).pow(2) }
		}

		// No edge, a wide halo: bright close to the cover, then a long, faint tail
		FocusFrameStyle.HALO -> bands.fade(0f, HALO_REACH_DP * density) { t ->
			val near = if (t < HALO_INNER_PART) HALO_INNER_ALPHA * (1 - t / HALO_INNER_PART).pow(2) else 0f
			near + HALO_OUTER_ALPHA * (1 - t).pow(HALO_OUTER_POWER)
		}

		// Light falling from the edge into the cover, at most half way into a narrow one, and a breath outside
		FocusFrameStyle.INNER_GLOW -> {
			val reach = min(INNER_GLOW_REACH_DP * density, min(width, height) / 2)
			bands.fade(0f, -reach) { t -> INNER_GLOW_ALPHA * (1 - t).pow(2) }
			bands.fade(0f, INNER_GLOW_OUTSIDE_DP * density) { t -> INNER_GLOW_OUTSIDE_ALPHA * (1 - t).pow(2) }
		}

		FocusFrameStyle.OFF -> Unit
	}
	return bands
}

/** A line of [width] px lying just inside the cover's edge. */
private fun MutableList<FocusFrameBand>.edge(width: Float, alpha: Float) {
	add(FocusFrameBand(offset = -width / 2, width = width, alpha = alpha))
}

/**
 * Bands from offset [from] (at the cover's edge) to [to], with the alpha [alpha] gives for the middle of each band as a
 * fraction of the way (0 at [from], 1 at [to]).
 */
private inline fun MutableList<FocusFrameBand>.fade(from: Float, to: Float, alpha: (Float) -> Float) {
	val length = abs(to - from)
	if (length <= 0f) return
	val count = ceil(length / MAX_BAND_PX).toInt().coerceIn(1, MAX_BANDS)
	val step = (to - from) / count
	for (i in 0 until count) {
		val fraction = (i + 0.5f) / count
		val value = alpha(fraction)
		if (value >= MIN_ALPHA) add(FocusFrameBand(offset = from + step * (i + 0.5f), width = abs(step), alpha = value))
	}
}
