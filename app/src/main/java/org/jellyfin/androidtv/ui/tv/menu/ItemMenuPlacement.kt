package org.jellyfin.androidtv.ui.tv.menu

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Where a card is when it asks for its menu: its bounds in window pixels without the focus zoom, and the zoom it has
 * while focused. Taken once when the menu opens, never while the card is only shown.
 */
@Immutable
data class TvMenuAnchor(
	val left: Float,
	val top: Float,
	val right: Float,
	val bottom: Float,
	val zoom: Float,
) {
	companion object {
		/**
		 * The anchor of a card that shows the bounds [left] to [bottom] right now, zoomed by [currentScale] around its
		 * centre: the zoom may still be on its way to [zoom] when MENU comes right after the focus.
		 */
		fun fromVisible(left: Float, top: Float, right: Float, bottom: Float, currentScale: Float, zoom: Float): TvMenuAnchor {
			val scale = if (currentScale > 0f) currentScale else 1f
			val centerX = (left + right) / 2
			val centerY = (top + bottom) / 2
			val halfWidth = (right - left) / scale / 2
			val halfHeight = (bottom - top) / scale / 2
			return TvMenuAnchor(centerX - halfWidth, centerY - halfHeight, centerX + halfWidth, centerY + halfHeight, zoom)
		}
	}
}

/** Measures where a card is, for its menu: once when it opens, then while the menu follows it ([ItemMenuFollow]). */
fun interface TvMenuAnchorSource {
	/** The card's anchor now, null once the card is gone. */
	fun measure(): TvMenuAnchor?
}

/**
 * Follows the card of an open menu, frame by frame: a list may still scroll the card into place when MENU comes right
 * after the focus moved, and the menu has to end up beside the card, not where it was mid-way. Stops once the card stood
 * still for [stillFrames] frames, is gone, or after [maxFrames], so an open menu costs nothing after that.
 */
class ItemMenuFollow(
	anchor: TvMenuAnchor,
	private val stillFrames: Int = 6,
	private val maxFrames: Int = 120,
) {
	/** Where the menu belongs now. */
	var anchor = anchor
		private set

	private var still = 0
	private var frames = 0

	/** Takes the anchor [measured] in a frame; whether to measure again in the next one. */
	fun onFrame(measured: TvMenuAnchor?): Boolean {
		if (measured == null) return false
		frames++
		if (measured.closeTo(anchor)) {
			still++
		} else {
			anchor = measured
			still = 0
		}
		return still < stillFrames && frames < maxFrames
	}

	private fun TvMenuAnchor.closeTo(other: TvMenuAnchor) =
		abs(left - other.left) < MOVE_PX && abs(top - other.top) < MOVE_PX &&
			abs(right - other.right) < MOVE_PX && abs(bottom - other.bottom) < MOVE_PX && zoom == other.zoom

	private companion object {
		/** Less than half a pixel puts the menu at the same place. */
		const val MOVE_PX = 0.5f
	}
}

/** Where the card menu goes: beside the zoomed card, top aligned with it, never over the edge of the window. */
object ItemMenuPlacement {
	/**
	 * Top left corner of a menu of [menu] size for [anchor] in a window of [window] size: right of the zoomed card,
	 * [gap] away from it, or left of it when it does not fit on the right; if it fits on neither side, on the side with
	 * more room, pushed inside. Vertically top aligned with the zoomed card and moved up or down into the window. Keeps
	 * [margin] to every edge of the window.
	 */
	fun position(anchor: TvMenuAnchor, menu: IntSize, window: IntSize, gap: Int, margin: Int): IntOffset {
		val centerX = (anchor.left + anchor.right) / 2
		val centerY = (anchor.top + anchor.bottom) / 2
		val halfWidth = (anchor.right - anchor.left) * anchor.zoom / 2
		val halfHeight = (anchor.bottom - anchor.top) * anchor.zoom / 2
		val cardLeft = (centerX - halfWidth).roundToInt()
		val cardRight = (centerX + halfWidth).roundToInt()
		val cardTop = (centerY - halfHeight).roundToInt()

		val minX = margin
		val maxX = max(minX, window.width - margin - menu.width)
		val rightX = cardRight + gap
		val leftX = cardLeft - gap - menu.width
		val x = when {
			rightX <= maxX -> rightX
			leftX >= minX -> leftX
			// Room on neither side: the wider side, over the card rather than over the edge
			window.width - cardRight >= cardLeft -> rightX.coerceIn(minX, maxX)
			else -> leftX.coerceIn(minX, maxX)
		}

		val minY = margin
		val maxY = max(minY, window.height - margin - menu.height)
		return IntOffset(x, cardTop.coerceIn(minY, maxY))
	}
}
