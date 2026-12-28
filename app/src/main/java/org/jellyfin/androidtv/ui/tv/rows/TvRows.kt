package org.jellyfin.androidtv.ui.tv.rows

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.tv.card.CardModel
import org.jellyfin.androidtv.ui.tv.card.LocalCardEnvironment
import org.jellyfin.androidtv.ui.tv.card.TvCard
import org.jellyfin.androidtv.ui.tv.focus.FocusAnchor
import org.jellyfin.androidtv.ui.tv.focus.FocusMemories
import org.jellyfin.androidtv.ui.tv.focus.FocusMemory
import org.jellyfin.androidtv.ui.tv.focus.FollowFocusOnRemoval
import org.jellyfin.androidtv.ui.tv.focus.RestoreFocusOnResume
import org.jellyfin.androidtv.ui.tv.focus.KeepScrollPosition
import org.jellyfin.androidtv.ui.tv.focus.anchorKeys
import org.jellyfin.androidtv.ui.tv.focus.focusAnchor
import org.jellyfin.androidtv.ui.tv.focus.focusAnchorHost
import org.jellyfin.androidtv.ui.tv.focus.rememberFocusAnchorHost
import org.jellyfin.androidtv.ui.tv.list.CenterBringIntoViewSpec
import org.jellyfin.androidtv.ui.tv.list.keyRepeatBrakeList
import org.jellyfin.androidtv.ui.tv.menu.TvItemMenu
import org.jellyfin.androidtv.ui.tv.menu.TvItemMenus
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import org.jellyfin.androidtv.ui.tv.menu.itemMenuKeyGuard


/** The selected row's header sits this far below the top of the rows area, as in the leanback home screen. */
internal val RowAlignTop = 36.dp
val RowPaddingStart = 56.dp

/** More room between circles: the names below them always stand there. */
private val RoundGap = 11.dp

/** Room above and below the cards of a row; more around large cards, see [rowPadding]. */
private const val ROW_PADDING = 8f
/** What the title of a row leaves free below its letters, and a card with the title of the next row between their texts. */
private const val SPARE_ABOVE = 5.5f
private const val SPARE_BELOW = 6f
private const val CARD_TEXT = 32f

/**
 * Room above and below the cards of a row, in dp: the focused card grows by [scale] around its middle and must not reach
 * the title of its row nor that of the next one. The usual cards fit into the usual room.
 */
internal fun rowPadding(cards: List<CardModel>, scale: Float): Pair<Float, Float> {
	val tallest = cards.maxOfOrNull { it.heightDp + if (it.preview) CARD_TEXT else 0f } ?: 0f
	val growth = tallest * (scale - 1f) / 2f
	return maxOf(ROW_PADDING, growth - SPARE_ABOVE) to maxOf(ROW_PADDING, growth - SPARE_BELOW)
}

/** Scroll offset of a card that sits in the middle of a row as wide as [viewport], which starts [padding] in from the edge. */
internal fun middleOffset(viewport: Float, padding: Float, card: Float): Float = padding - (viewport - card) / 2f

/**
 * Whether the page shows everything from its top to the end of the row [last] without scrolling. Reckoned from the
 * header, so it does not depend on where the page is; false while one of them is out of view.
 */
private fun LazyListLayoutInfo.fitsFromTop(last: Int): Boolean {
	val header = visibleItemsInfo.firstOrNull()?.takeIf { it.index == 0 } ?: return false
	// Without a row below yet (it still loads) what is there counts
	val end = visibleItemsInfo.firstOrNull { it.index == minOf(last, totalItemsCount - 1) } ?: return false
	return end.offset + end.size - header.offset <= viewportEndOffset
}

/** Below a header that is a row itself (details page) the selected row leaves room for the buttons of the header. */
private val RowAlignBelowHeader = 130.dp

// Built outside the visible part (fraction of the viewport): about one row ahead, and two or three cards in a row
private const val ROWS_AHEAD = 0.5f
private const val ROWS_BEHIND = 0.25f
private const val CARDS_AHEAD = 0.3f
private const val CARDS_BEHIND = 0.15f

/** The column never scrolls by itself: it moves the selected row to its place when the row changes. */
@OptIn(ExperimentalFoundationApi::class)
private val NoBringIntoViewSpec = object : BringIntoViewSpec {
	override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

/** Past the end of a short row Compose would go on to a button of the header, far above. */
private val FocusDirection.isSideways get() = this == FocusDirection.Left || this == FocusDirection.Right

/** What the cards of [TvRows] do; rows and cards are named by their keys, which stay right while rows come and go. */
@Stable
interface TvRowActions {
	/** A card got the focus; [key] null: something in the row that is no item (a notification). */
	fun onFocused(rowKey: String, key: String?)
	fun onClick(rowKey: String, key: String, anchor: TvMenuAnchorSource)
	fun onMenu(rowKey: String, key: String, anchor: TvMenuAnchorSource)
	fun onPlay(rowKey: String, key: String, anchor: TvMenuAnchorSource)
	fun takesPlay(rowKey: String, key: String): Boolean
}

/** Focus and position of a screen of rows; the memories live in the screen's TvFocusViewModel. */
@Stable
class TvRowsState(
	/** The focused row and the position of the column. */
	val column: FocusMemory,
	/** The focused card and the position of every row. */
	val rows: FocusMemories,
) {
	/** On the rows: asks for the focus on the remembered card. */
	val focusRequester = FocusRequester()

	/** Index of the row with the focus. */
	val focusedRow = mutableIntStateOf(-1)

	/** Turns true with the first key pressed in the rows, see [TvRows]. */
	val moved = mutableStateOf(false)
}

/** What a row of its own ([TvRows] otherRow) needs to take part in the focus of the column. */
@Stable
class TvRowScope internal constructor(
	val rowIndex: Int,
	val gap: Int,
	val memory: FocusMemory,
	private val state: TvRowsState,
) {
	/** A card of the row [rowKey] got the focus. */
	fun focused(rowKey: String, cardKey: Any, index: Int) {
		memory.anchor = FocusAnchor(cardKey, index)
		state.column.anchor = FocusAnchor(rowKey, rowIndex)
		state.focusedRow.intValue = rowIndex
	}
}

/**
 * A screen of rows in Compose (home, favorites, search, overviews): one lazy column of lazy rows of [TvCard]s. Moving the focus
 * changes the selected row index (scrolls the column) and nothing else of the screen.
 *
 * [state] remembers the focused row and the column's position, the focused card and position of every row, so a row
 * scrolled out of view and the whole screen back from a details page start where they were left.
 * [TvRowsState.moved] turns true with the first key pressed in the rows: until then the first row is the start, as in
 * leanback, also when rows arrive above the one focused first (the recently added rows load after resume and next up).
 * [takeFocus] false leaves the first focus where it is (the search field). [fallbackFocus] moves the focus out of the
 * rows when the last one goes away while it has the focus, and says whether it is there; once it is, rows arriving later
 * leave it there. [rowGap] is more room between the rows. [otherRow] draws the rows that are no [ItemRow]. With
 * [headerRow] the first row is the header of the page: it starts at the very top and scrolls away with the rows.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun TvRows(
	rows: List<TvColumnRow>,
	state: TvRowsState,
	gap: Int,
	actions: TvRowActions,
	menus: TvItemMenus,
	fallbackFocus: () -> Boolean,
	modifier: Modifier = Modifier,
	takeFocus: Boolean = true,
	rowGap: Dp = 0.dp,
	headerRow: Boolean = false,
	otherRow: @Composable TvRowScope.(TvColumnRow) -> Unit = {},
) {
	val column = state.column
	val focusedRow = state.focusedRow
	val moved = state.moved
	val scope = rememberCoroutineScope()
	// By the keys only: a section update brings a new list with the same rows, and new keys would start the focus
	// handover below over (its focused row is gone by then, so it would give up)
	val rowKeyList = rows.map { it.key }
	val rowKeys = remember(rowKeyList) { rowKeyList.anchorKeys { it } }
	val listState = remember(column) {
		val position = column.initialPosition(rowKeys)
		LazyListState(LazyLayoutCacheWindow(ROWS_AHEAD, ROWS_BEHIND), position.index, position.offset)
	}
	val focus = rememberFocusAnchorHost(column, listState)
	column.KeepScrollPosition(listState, rowKeys)
	val firstFocus = remember(takeFocus) { FirstRowFocus(takeFocus) }
	// The focused row went away (it has nothing left to show): the row now at its place takes the focus, or with no row
	// left (the last notification dismissed on a server without sections) [fallbackFocus]
	val handOut = remember(firstFocus, fallbackFocus) { { firstFocus.handOut(fallbackFocus) } }
	focus.FollowFocusOnRemoval(rowKeys, handOut)
	focus.RestoreFocusOnResume(rowKeys)

	BoxWithConstraints(
		modifier = modifier
			.itemMenuKeyGuard(menus)
			.focusProperties { onExit = { if (requestedFocusDirection.isSideways) cancelFocusChange() } }
			.focusGroup()
	) {
		val viewport = maxHeight
		val width = maxWidth
		CompositionLocalProvider(LocalBringIntoViewSpec provides NoBringIntoViewSpec) {
			LazyColumn(
				state = listState,
				// Room above for the selected row and below so the last row can move up to the same place
				contentPadding = PaddingValues(top = if (headerRow) 0.dp else RowAlignTop, bottom = viewport),
				verticalArrangement = Arrangement.spacedBy(rowGap),
				modifier = Modifier
					.focusRequester(state.focusRequester)
					// Coming down from the toolbar (or back from a details page) lands on the row that had the focus
					.focusAnchorHost(focus, rowKeys)
					.onPreviewKeyEvent { event ->
						if (event.type == KeyEventType.KeyDown) moved.value = true
						false
					}
					.keyRepeatBrakeList(
						layoutInfo = { listState.layoutInfo },
						focusedIndex = { focusedRow.intValue },
					),
			) {
				itemsIndexed(rows, key = { _, row -> row.key }, contentType = { _, row -> row.contentType }) { rowIndex, row ->
					val memory = remember(row.key) { state.rows[row.key] }
					val scope = remember(state, rowIndex, gap, memory) { TvRowScope(rowIndex, gap, memory, state) }
					if (row is ItemRow) scope.CardRow(row, width, actions) else scope.otherRow(row)
				}
			}
		}
	}

	// The rows arrive after the screen (or are there at once when it comes back): focus the remembered card, the first
	// one of the first row the first time, unless something already has the focus. A row arriving on top before the
	// focus landed starts over, so the focus lands in the row that is first now.
	LaunchedEffect(rows.firstOrNull()?.key) {
		if (rows.isEmpty() || !firstFocus.pending) return@LaunchedEffect
		// The column holds on to the row that came first: the start is the top
		if (column.anchor == null && listState.firstVisibleItemIndex != 0) listState.scrollToItem(0)
		focus.restoreFocus(rowKeys)
		firstFocus.done()
	}

	// Rows arrived above the focused one before anything was pressed: back to the top
	LaunchedEffect(rows.firstOrNull()?.key) {
		if (rows.isEmpty() || moved.value || !focus.hasFocus || listState.firstVisibleItemIndex == 0) return@LaunchedEffect
		column.anchor = null
		// Always scroll: the new first row can already count as placed while it sits in the top padding, mostly out of view,
		// and focusing it then does not move the column (its focused row index stays 0)
		listState.scrollToItem(0)
		if (moved.value) return@LaunchedEffect
		focus.restoreFocus(rowKeys, force = true, abort = { moved.value })
	}

	// Rows came or went above the focused one after a key was pressed (notifications appear and leave live): its card
	// keeps the focus without a focus event, so the selected row is set anew, or the next step would not move the column.
	// Before the first key the effect above takes the focus back to the top.
	LaunchedEffect(rowKeys) {
		if (!moved.value || !focus.hasFocus) return@LaunchedEffect
		val index = column.focusedIndex(rowKeys)
		if (index >= 0) focusedRow.intValue = index
	}

	// The card menu; once it is closed the focus is back on the card it was opened on
	TvItemMenu(menus, onClosed = { scope.launch { focus.restoreFocus(rowKeys) } })

	// The selected row moves to its place below the header
	val currentRows by rememberUpdatedState(rows)
	val alignBelowHeader = with(LocalDensity.current) { RowAlignBelowHeader.roundToPx() }
	LaunchedEffect(listState) {
		// The selected row outlives the view, but rows above it may have come or gone while a details page was open: its
		// old index would scroll the column away from the restored position and back once the card has the focus again
		focusedRow.intValue = column.focusedIndex(rowKeys)
		snapshotFlow {
			val row = focusedRow.intValue
			val first = if (currentRows.getOrNull(row - 1)?.holdsNext == true) row - 1 else row
			// A row with its own below, and all of it in view from the top: the page stays there
			val fits = headerRow && currentRows.getOrNull(first)?.holdsNext == true && listState.layoutInfo.fitsFromTop(first + 1)
			if (fits) 0 else first
		}
			.filter { it >= 0 }
			.collect { row ->
				val offset = if (headerRow && row > 0) -alignBelowHeader else 0
				scope.launch { listState.animateScrollToItem(row, offset) }
			}
	}
}

private val TvColumnRow.contentType: Any get() = this::class

/**
 * Whether the focus still has to be put into the rows after they arrive: the first time, and again only when the last
 * row went away with the focus and nothing outside took it over. A focus handed to the toolbar stays there when the
 * sections arrive later, the user may be moving in it by then. Plain field, only touched by effects.
 */
internal class FirstRowFocus(pending: Boolean = true) {
	var pending = pending
		private set

	fun done() {
		pending = false
	}

	/** Moves the focus out of the rows with [fallback] as the last row goes away; returns whether it is there. */
	fun handOut(fallback: () -> Boolean): Boolean = fallback().also { landed -> pending = !landed }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun TvRowScope.CardRow(row: ItemRow, width: Dp, actions: TvRowActions) {
	val density = LocalDensity.current
	val keys = remember(row.entries) { row.entries.anchorKeys { it.model.key } }
	// A row coming back into view, or with the screen back from a details page, starts where it was left
	val rowState = remember(memory, memory.starts) {
		val saved = memory.initialPosition(keys)
		// Where the focus will put it, so nothing moves when it comes
		val position = if (saved.offset != FocusMemory.IN_THE_MIDDLE) saved else {
			val card = row.entries.getOrNull(saved.index)?.model?.widthDp ?: 0f
			saved.copy(offset = with(density) { middleOffset(width.value, RowPaddingStart.value, card).dp.roundToPx() })
		}
		LazyListState(LazyLayoutCacheWindow(CARDS_AHEAD, CARDS_BEHIND), position.index, position.offset)
	}
	val focus = rememberFocusAnchorHost(memory, rowState)
	memory.KeepScrollPosition(rowState, keys)
	// A refreshed row that lost the focused card hands the focus to its neighbour
	focus.FollowFocusOnRemoval(keys)
	val focusedIndex = remember { mutableIntStateOf(-1) }
	val rowScope = this
	// Only strings captured by the cards' callbacks: a refreshed row (new row object) does not recompose its cards
	val rowKey = row.key
	val scale = LocalCardEnvironment.current.motion.cardScale
	val (above, below) = remember(row.entries, scale) { rowPadding(row.entries.map { it.model }, scale) }

	Column {
		row.title?.let { title ->
			Text(
				text = title,
				fontSize = 20.sp,
				color = EphyroColors.Text,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.padding(start = RowPaddingStart, bottom = 4.dp),
			)
		}
		CompositionLocalProvider(LocalBringIntoViewSpec provides CenterBringIntoViewSpec) {
			LazyRow(
				state = rowState,
				contentPadding = PaddingValues(start = RowPaddingStart, top = above.dp, end = RowPaddingStart, bottom = below.dp),
				horizontalArrangement = Arrangement.spacedBy(gap.dp + if (row.entries.firstOrNull()?.model?.round == true) RoundGap else 0.dp),
				// Coming into the row lands on the card it had the focus on
				modifier = Modifier
					.focusAnchor(rowKey)
					.focusAnchorHost(focus, keys)
					.keyRepeatBrakeList(
						layoutInfo = { rowState.layoutInfo },
						focusedIndex = { focusedIndex.intValue },
					),
			) {
				itemsIndexed(row.entries, key = { _, entry -> entry.model.key }, contentType = { _, _ -> 0 }) { index, entry ->
					val cardKey = entry.model.key
					TvCard(
						model = entry.model,
						onClick = { anchor -> actions.onClick(rowKey, cardKey, anchor) },
						onFocused = {
							focusedIndex.intValue = index
							rowScope.focused(rowKey, cardKey, index)
							actions.onFocused(rowKey, cardKey)
						},
						onMenu = { anchor -> actions.onMenu(rowKey, cardKey, anchor) },
						onPlay = { anchor -> actions.onPlay(rowKey, cardKey, anchor) },
						takesPlay = { actions.takesPlay(rowKey, cardKey) },
					)
				}
			}
		}
	}
}
