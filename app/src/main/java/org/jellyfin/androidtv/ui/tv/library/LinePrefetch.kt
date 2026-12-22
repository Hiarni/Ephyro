package org.jellyfin.androidtv.ui.tv.library

import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.lazy.grid.LazyGridLayoutInfo
import androidx.compose.foundation.lazy.grid.LazyGridPrefetchScope
import androidx.compose.foundation.lazy.grid.LazyGridPrefetchStrategy
import androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState
import androidx.compose.foundation.lazy.layout.NestedPrefetchScope

/**
 * Builds the next lines of a library grid ahead of time, in the direction the selection last moved, while the grid
 * rests between two frames or key presses.
 *
 * Compose's own cache window did not do this for our grids (umbau/messwerte.md, Probe A Runde 1): at rest it filled
 * the window above the visible lines and only started the line entering at the bottom when the next scroll began,
 * so every step down composed a whole line (11 cards, ~25 ms) inside the first animation frame. Here the direction
 * comes from the visible lines themselves, not from the sign of scroll deltas.
 *
 * Lines are built one after the other, most important first: the prefetch queue orders requests of equal priority
 * arbitrarily (a heap), so with several lines queued the line behind was often built before the one needed next.
 *
 * It also tells a held key when the next step can be shown without building a line inside a frame ([readyToMove]):
 * holding then moves as fast as lines get ready, with every frame on time, instead of faster with every step a
 * frame of 100 ms and more (umbau/messwerte.md, Probe A Runde 2).
 *
 * Beyond the built lines it reports one more line in the direction of travel to [onImageLine], whose covers are
 * only loaded into the disk cache (like the leanback grid's three lines ahead): no composition, so it costs no frame.
 * When the grid shows other entries or is left, [onImageLineReset] is told, so covers still loading for the old
 * entries are cancelled even if the new grid reports no line at all (it fits on the screen).
 */
@OptIn(ExperimentalFoundationApi::class)
class LinePrefetch(
	private val lines: Int,
	private val ahead: Int = LINES_AHEAD,
	private val behind: Int = LINES_BEHIND,
	/**
	 * Called with the item indices of the line after the built ones and the direction of travel, once per new line
	 * (again after [reset]). Runs on the main thread inside the grid's layout: only hand the work on. Null: nothing.
	 */
	onImageLine: ((indices: IntRange, forward: Boolean) -> Unit)? = null,
	/**
	 * Called on [reset] and [forgetDisposed]: the reported lines belong to entries no longer shown. Hook up the
	 * cancelling of their covers here (CardImagePrefetcher.cancel). Main thread. Null: nothing.
	 */
	onImageLineReset: (() -> Unit)? = null,
) : LazyGridPrefetchStrategy {
	private val imageLine = ImageLineReporter(onImageLine, onImageLineReset)
	private var scope: LazyGridPrefetchScope? = null
	private var wanted = emptyList<Int>()
	private var visible = IntRange.EMPTY
	private var lastLineOfGrid = -1
	private var lastFirstLine = -1
	private var forward = true
	private var waitingSince = 0L

	/** Built lines, with the handles that release them again. */
	private val ready = HashMap<Int, List<LazyLayoutPrefetchState.PrefetchHandle>>()
	private var building = NONE
	private var buildingHandles = emptyList<LazyLayoutPrefetchState.PrefetchHandle>()

	/** Forgets everything built ahead and releases it: the grid shows other entries now (new filter, sort or letter). */
	fun reset() = forget(release = true)

	/**
	 * Forgets everything built ahead without releasing it: the grid's composition is gone (the screen was left). Its
	 * built lines were disposed with it, and the grid is detached by then: releasing them would throw.
	 */
	fun forgetDisposed() = forget(release = false)

	private fun forget(release: Boolean) {
		if (release) {
			stopBuilding()
			ready.values.forEach { handles -> handles.forEach { it.cancel() } }
		}
		building = NONE
		buildingHandles = emptyList()
		ready.clear()
		scope = null
		wanted = emptyList()
		visible = IntRange.EMPTY
		lastLineOfGrid = -1
		lastFirstLine = -1
		forward = true
		waitingSince = 0L
		imageLine.reset()
	}

	/**
	 * Whether a held key may take the next step in this direction now: the line that the step scrolls in is built
	 * (or there is none). Otherwise that line is hurried and the step waits, at most [MAX_WAIT_MS], so a stuck
	 * prefetch never stops the key.
	 */
	fun readyToMove(towardsEnd: Boolean): Boolean {
		if (visible.isEmpty()) return true
		val entering = if (towardsEnd) visible.last + 1 else visible.first - 1
		if (entering < 0 || entering > lastLineOfGrid || entering in ready) {
			waitingSince = 0L
			return true
		}
		val now = SystemClock.uptimeMillis()
		if (waitingSince == 0L) waitingSince = now
		if (now - waitingSince >= MAX_WAIT_MS) {
			waitingSince = 0L
			return true
		}
		if (building == entering) buildingHandles.forEach { it.markAsUrgent() }
		return false
	}

	override fun LazyGridPrefetchScope.onScroll(delta: Float, layoutInfo: LazyGridLayoutInfo) = update(layoutInfo)

	override fun LazyGridPrefetchScope.onVisibleItemsUpdated(layoutInfo: LazyGridLayoutInfo) = update(layoutInfo)

	// Cards contain no lazy layouts
	override fun NestedPrefetchScope.onNestedPrefetch(firstVisibleItemIndex: Int) = Unit

	private fun LazyGridPrefetchScope.update(layoutInfo: LazyGridLayoutInfo) {
		scope = this
		if (layoutInfo.totalItemsCount == 0) return
		val visible = visibleLines(layoutInfo) ?: return
		this@LinePrefetch.visible = visible
		if (lastFirstLine >= 0 && visible.first != lastFirstLine) forward = visible.first > lastFirstLine
		lastFirstLine = visible.first
		lastLineOfGrid = (layoutInfo.totalItemsCount - 1) / lines.coerceAtLeast(1)
		wanted = wantedLines(visible.first, visible.last, forward, ahead, behind, lastLineOfGrid)
		imageLine.update(
			imageLineItems(visible.first, visible.last, forward, ahead, lastLineOfGrid, lines, layoutInfo.totalItemsCount),
			forward,
		)

		// Built lines that left the window: release them (on screen they are in use, nothing to release)
		val iterator = ready.entries.iterator()
		while (iterator.hasNext()) {
			val (line, handles) = iterator.next()
			if (line in wanted) continue
			if (line !in visible) handles.forEach { it.cancel() }
			iterator.remove()
		}
		// The line being built is no longer the most important one (the selection moved on or turned round)
		if (building != NONE && building != nextLine()) stopBuilding()
		buildNext()
	}

	private fun nextLine() = wanted.firstOrNull { it !in ready } ?: NONE

	private fun buildNext() {
		if (building != NONE) return
		val scope = scope ?: return
		val line = nextLine()
		if (line == NONE) return
		building = line
		val handles = scope.scheduleLinePrefetch(line) { onBuilt(lineIndex) }
		// Built right away (nothing to compose): keep its handles with it
		if (building == line) buildingHandles = handles else ready.computeIfPresent(line) { _, _ -> handles }
	}

	// Called once the whole line is composed and measured
	private fun onBuilt(line: Int) {
		if (line != building) return
		ready[line] = buildingHandles
		building = NONE
		buildingHandles = emptyList()
		buildNext()
	}

	private fun stopBuilding() {
		if (building == NONE) return
		if (building !in visible) buildingHandles.forEach { it.cancel() }
		building = NONE
		buildingHandles = emptyList()
	}

	/** The lines really on screen: pinned cards (the focused one scrolled away by touch) count as visible items too. */
	private fun visibleLines(layoutInfo: LazyGridLayoutInfo): IntRange? {
		val vertical = layoutInfo.orientation == Orientation.Vertical
		val start = layoutInfo.viewportStartOffset
		val end = layoutInfo.viewportEndOffset
		var firstLine = Int.MAX_VALUE
		var lastLine = Int.MIN_VALUE
		for (item in layoutInfo.visibleItemsInfo) {
			val line = if (vertical) item.row else item.column
			if (line < 0) continue
			val offset = if (vertical) item.offset.y else item.offset.x
			val size = if (vertical) item.size.height else item.size.width
			if (offset + size <= start || offset >= end) continue
			if (line < firstLine) firstLine = line
			if (line > lastLine) lastLine = line
		}
		return if (firstLine <= lastLine) firstLine..lastLine else null
	}

	companion object {
		const val LINES_AHEAD = 2
		const val LINES_BEHIND = 1
		const val MAX_WAIT_MS = 300L
		private const val NONE = -1

		/**
		 * The lines to build around the visible ones [firstLine]..[lastLine], most important first: [ahead] lines in
		 * the direction of travel, then [behind] lines on the other side (so turning round does not build the line
		 * just left inside a frame). At an end of the grid the lines on the other side come first.
		 */
		fun wantedLines(
			firstLine: Int,
			lastLine: Int,
			forward: Boolean,
			ahead: Int,
			behind: Int,
			lastLineOfGrid: Int,
		): List<Int> {
			val below = ((lastLine + 1)..minOf(lastLine + ahead, lastLineOfGrid)).toList()
			val above = (firstLine - 1 downTo maxOf(firstLine - ahead, 0)).toList()
			val (front, back) = if (forward) below to above else above to below
			if (front.isEmpty()) return back
			return front + back.take(behind)
		}

		/**
		 * The item indices of the line after the [ahead] built ones in the direction of travel, whose covers are loaded
		 * ahead into the disk cache; null at an end of the grid. A line holds [lines] items, the last one maybe fewer.
		 */
		fun imageLineItems(
			firstLine: Int,
			lastLine: Int,
			forward: Boolean,
			ahead: Int,
			lastLineOfGrid: Int,
			lines: Int,
			totalItems: Int,
		): IntRange? {
			val line = if (forward) lastLine + ahead + 1 else firstLine - ahead - 1
			if (line < 0 || line > lastLineOfGrid) return null
			val perLine = lines.coerceAtLeast(1)
			val first = line * perLine
			val last = minOf(first + perLine, totalItems) - 1
			return if (first <= last) first..last else null
		}
	}
}

/**
 * Hands the image line to its listener once per line and direction: the prefetch updates on every scroll frame. A
 * line reported while only partly loaded is reported again once it holds more items.
 */
internal class ImageLineReporter(
	private val listener: ((indices: IntRange, forward: Boolean) -> Unit)?,
	private val onReset: (() -> Unit)? = null,
) {
	private var last: IntRange? = null
	private var lastForward = true

	fun update(indices: IntRange?, forward: Boolean) {
		if (listener == null || indices == null) return
		if (indices == last && forward == lastForward) return
		last = indices
		lastForward = forward
		listener.invoke(indices, forward)
	}

	/**
	 * The grid shows other entries or is gone: report the next line again, even if its indices are the same, and tell
	 * the listener's owner, since the next report may never come (a grid that fits on the screen has no such line).
	 */
	fun reset() {
		last = null
		lastForward = true
		onReset?.invoke()
	}
}
