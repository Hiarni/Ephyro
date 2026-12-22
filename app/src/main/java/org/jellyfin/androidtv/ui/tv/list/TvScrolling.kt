@file:OptIn(ExperimentalFoundationApi::class)

package org.jellyfin.androidtv.ui.tv.list

import android.view.KeyEvent
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent

/** Scroll duration of leanback's grid views when the focus moves one line (default smooth scroller, about 150 ms). */
private const val SCROLL_MS = 150

/**
 * Leanback's window alignment: the focused line moves to the middle of the list, the start and the end of the content
 * stay at the edges (a lazy layout cannot scroll past them). Without it Compose only scrolls the minimum, so the focus
 * would run along the bottom edge.
 */
val CenterBringIntoViewSpec: BringIntoViewSpec = object : BringIntoViewSpec {
	@Suppress("DEPRECATION")
	override val scrollAnimationSpec: AnimationSpec<Float> = tween(SCROLL_MS, easing = CubicBezierEasing(0.2f, 0f, 0.2f, 1f))

	override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
		offset + size / 2f - containerSize / 2f
}

/**
 * Decides whether a repeated arrow key (key held down) may move the focus on, or must wait: it waits while the item
 * with the focus is not yet fully visible, i.e. the scroll of the previous step is still more than its last line away.
 * Leanback drops moves in the same situation ("pending moves"); without it a held key outruns the drawing and the
 * list jumps. The first press, key-up events and non-repeats always pass.
 */
object KeyRepeatBrake {
	/**
	 * @param repeatCount the key event's repeat count
	 * @param focusedStart start of the focused item in the scroll direction (px, relative to the viewport start), null
	 * if the focused item is not placed at all
	 * @param focusedEnd end of the focused item in the scroll direction
	 * @param viewportEnd the end of the viewport in the scroll direction (px)
	 * @param lineSize size of one line (item plus spacing) in the scroll direction
	 */
	fun shouldDrop(
		repeatCount: Int,
		focusedStart: Int?,
		focusedEnd: Int?,
		viewportStart: Int,
		viewportEnd: Int,
		lineSize: Int,
	): Boolean {
		if (repeatCount == 0) return false
		if (focusedStart == null || focusedEnd == null) return true
		// Still more than one line of scrolling to go before the focused item is fully in view
		return focusedStart < viewportStart - lineSize || focusedEnd > viewportEnd + lineSize
	}
}

private val arrowKeys = setOf(
	KeyEvent.KEYCODE_DPAD_UP,
	KeyEvent.KEYCODE_DPAD_DOWN,
	KeyEvent.KEYCODE_DPAD_LEFT,
	KeyEvent.KEYCODE_DPAD_RIGHT,
)

/**
 * Applies [KeyRepeatBrake] to a lazy grid; [focusedIndex] returns the index of the item that has the focus. A held
 * key along the scroll axis also waits for [readyToMove] (towards the end or the start of the grid). [rtl]: a
 * horizontal grid runs right to left, so left goes towards its end.
 */
fun Modifier.keyRepeatBrake(
	layoutInfo: () -> LazyGridLayoutInfo,
	focusedIndex: () -> Int,
	vertical: Boolean,
	rtl: Boolean = false,
	readyToMove: (towardsEnd: Boolean) -> Boolean = { true },
) = onPreviewKeyEvent { event ->
	val native = event.nativeKeyEvent
	if (native.action != KeyEvent.ACTION_DOWN || native.repeatCount == 0 || native.keyCode !in arrowKeys) {
		return@onPreviewKeyEvent false
	}
	val forward = if (rtl) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
	val backward = if (rtl) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
	val towardsEnd = when (native.keyCode) {
		if (vertical) KeyEvent.KEYCODE_DPAD_DOWN else forward -> true
		if (vertical) KeyEvent.KEYCODE_DPAD_UP else backward -> false
		else -> null
	}
	if (towardsEnd != null && !readyToMove(towardsEnd)) return@onPreviewKeyEvent true
	val info = layoutInfo()
	val index = focusedIndex()
	val item = info.visibleItemsInfo.firstOrNull { it.index == index }
	val start = item?.let { if (vertical) it.offset.y else it.offset.x }
	val size = item?.let { if (vertical) it.size.height else it.size.width }
	KeyRepeatBrake.shouldDrop(
		repeatCount = native.repeatCount,
		focusedStart = start,
		focusedEnd = if (start != null && size != null) start + size else null,
		viewportStart = info.viewportStartOffset,
		viewportEnd = info.viewportEndOffset,
		lineSize = (size ?: 0) + info.mainAxisItemSpacing,
	)
}

/** Applies [KeyRepeatBrake] to a lazy row or column. */
fun Modifier.keyRepeatBrakeList(
	layoutInfo: () -> LazyListLayoutInfo,
	focusedIndex: () -> Int,
) = onPreviewKeyEvent { event ->
	val native = event.nativeKeyEvent
	if (native.action != KeyEvent.ACTION_DOWN || native.repeatCount == 0 || native.keyCode !in arrowKeys) {
		return@onPreviewKeyEvent false
	}
	val info = layoutInfo()
	val index = focusedIndex()
	val item = info.visibleItemsInfo.firstOrNull { it.index == index }
	KeyRepeatBrake.shouldDrop(
		repeatCount = native.repeatCount,
		focusedStart = item?.offset,
		focusedEnd = item?.let { it.offset + it.size },
		viewportStart = info.viewportStartOffset,
		viewportEnd = info.viewportEndOffset,
		lineSize = (item?.size ?: 0) + info.mainAxisItemSpacing,
	)
}
