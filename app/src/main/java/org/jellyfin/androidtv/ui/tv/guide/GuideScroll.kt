package org.jellyfin.androidtv.ui.tv.guide

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import kotlin.math.abs

/** Free minutes kept behind the selected time, so its program can be read. */
private const val MINUTES_BEHIND = 30

/** The list may be a little off from the animation: it only moves by whole pixels. */
private const val TOLERANCE_PX = 2f

/** Further away than this many screens the list jumps. */
private const val JUMP_SCREENS = 2

/**
 * Where the guide has to stand (in minutes) so the selection is in sight, from where it stands at [position] with room for
 * [visible] minutes. A move [sideways] shows the start of [cell]. Up and down only follows the selected [minute]: every
 * row has other times, and the guide would jump from side to side.
 */
internal fun guideScrollTarget(position: Float, visible: Float, cell: GuideCell?, minute: Int, sideways: Boolean, minutes: Int): Float {
	val target = when {
		cell == null -> position
		sideways && cell.start < position -> cell.start.toFloat()
		sideways && cell.end > position + visible -> minOf(cell.start.toFloat(), cell.end - visible)
		minute < position && cell.end < position + MINUTES_BEHIND -> cell.start.toFloat()
		minute > position + visible - MINUTES_BEHIND -> minOf(minute.toFloat(), minute + MINUTES_BEHIND - visible)
		else -> position
	}
	return target.coerceIn(0f, (minutes - visible).coerceAtLeast(0f))
}

/** The place of the list that shows [row] with a row to spare above and below; all in pixels. */
internal fun guideRowTarget(position: Float, visible: Int, row: Int, rows: Int, rowHeight: Int): Float {
	val spare = if (visible >= rowHeight * 3) rowHeight else 0
	val top = row * rowHeight - spare
	val bottom = (row + 1) * rowHeight + spare - visible
	val target = when {
		top < position -> top.toFloat()
		bottom > position -> bottom.toFloat()
		else -> position
	}
	return target.coerceIn(0f, (rows * rowHeight - visible).coerceAtLeast(0).toFloat())
}

/** Moves the list to the selected row; a held key carries the speed from one row to the next. */
@Stable
internal class GuideRowScroller(private val list: LazyListState) {
	private val animation = Animatable(0f)

	/** Of the animation the next key press cut off; [Animatable] itself forgets it then. */
	private var velocity = 0f

	suspend fun show(row: Int, rows: Int, rowHeight: Int, animate: Boolean) {
		val layout = list.layoutInfo
		val visible = layout.viewportEndOffset - layout.viewportStartOffset
		if (rows == 0 || visible <= 0) return
		val position = (list.firstVisibleItemIndex * rowHeight + list.firstVisibleItemScrollOffset).toFloat()
		val target = guideRowTarget(position, visible, row, rows, rowHeight)
		if (!animate || abs(target - position) > JUMP_SCREENS * visible) {
			velocity = 0f
			list.scrollToItem((target / rowHeight).toInt(), (target % rowHeight).toInt())
			return
		}
		if (abs(animation.value - position) > TOLERANCE_PX) {
			animation.snapTo(position)
			velocity = 0f
		}
		if (target == animation.value) return
		var last = animation.value
		animation.animateTo(target, spring(stiffness = Spring.StiffnessMediumLow), initialVelocity = velocity) {
			val value = value
			list.dispatchRawDelta(value - last)
			last = value
			this@GuideRowScroller.velocity = this.velocity
		}
		velocity = 0f
	}
}
