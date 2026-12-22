package org.jellyfin.androidtv.ui.tv.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Text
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

/** Zoom of the focused card in home rows: leanback's medium zoom (114 %). */
private const val HOME_FOCUS_SCALE = 1.14f

/** The selected row's header sits this far below the top of the rows area, as in the leanback home screen. */
private val RowAlignTop = 36.dp
private val RowPaddingStart = 56.dp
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

class HomeRowActions(
	val onFocused: (row: Int, index: Int) -> Unit,
	val onClick: (row: Int, index: Int) -> Unit,
	val onMenu: (row: Int, index: Int, anchor: TvMenuAnchorSource) -> Unit,
	val onPlay: (row: Int, index: Int, anchor: TvMenuAnchorSource) -> Unit,
	val takesPlay: (row: Int, index: Int) -> Boolean,
	/** A notification card got the focus: nothing is selected for the header and the backdrop. */
	val onNotificationFocused: (row: Int) -> Unit,
	val onNotificationClick: (NotificationCard) -> Unit,
)

/**
 * The rows of the home screen in Compose: one lazy column of lazy rows of [TvCard]s. Moving the focus changes the
 * selected row index (scrolls the column) and nothing else of the screen.
 *
 * [column] remembers the focused row and the column's position, [rowMemories] the focused card and position of every
 * row, so a row scrolled out of view and the whole screen back from a details page start where they were left.
 * [moved] turns true with the first key pressed in the rows: until then the first row is the start, as in leanback,
 * also when rows arrive above the one focused first (the recently added rows load after resume and next up).
 * [fallbackFocus] moves the focus out of the rows when the last one goes away while it has the focus, and says whether
 * it is there; once it is, rows arriving later leave it there.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun TvHomeRows(
	rows: List<HomeColumnRow>,
	focusedRow: MutableIntState,
	gap: Int,
	actions: HomeRowActions,
	focusRequester: FocusRequester,
	column: FocusMemory,
	rowMemories: FocusMemories,
	moved: MutableState<Boolean>,
	menus: TvItemMenus,
	fallbackFocus: () -> Boolean,
	modifier: Modifier = Modifier,
) {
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
	val firstFocus = remember { HomeFirstFocus() }
	// The focused row went away (it has nothing left to show): the row now at its place takes the focus, or with no row
	// left (the last notification dismissed on a server without sections) [fallbackFocus]
	val handOut = remember(firstFocus, fallbackFocus) { { firstFocus.handOut(fallbackFocus) } }
	focus.FollowFocusOnRemoval(rowKeys, handOut)
	focus.RestoreFocusOnResume(rowKeys)

	BoxWithConstraints(modifier = modifier.itemMenuKeyGuard(menus)) {
		val viewport = maxHeight
		CompositionLocalProvider(LocalBringIntoViewSpec provides NoBringIntoViewSpec) {
			LazyColumn(
				state = listState,
				// Room above for the selected row and below so the last row can move up to the same place
				contentPadding = PaddingValues(top = RowAlignTop, bottom = viewport),
				modifier = Modifier
					.focusRequester(focusRequester)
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
					val memory = remember(row.key) { rowMemories[row.key] }
					when (row) {
						is HomeRowUi -> HomeRow(
							rowIndex = rowIndex,
							row = row,
							gap = gap,
							actions = actions,
							column = column,
							memory = memory,
						)

						is HomeNotificationsRow -> NotificationsRow(
							rowIndex = rowIndex,
							row = row,
							gap = gap,
							actions = actions,
							column = column,
							memory = memory,
						)
					}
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
	LaunchedEffect(listState) {
		// The selected row outlives the view, but rows above it may have come or gone while a details page was open: its
		// old index would scroll the column away from the restored position and back once the card has the focus again
		focusedRow.intValue = column.focusedIndex(rowKeys)
		snapshotFlow { focusedRow.intValue }
			.filter { it >= 0 }
			.distinctUntilChanged()
			.collect { row -> scope.launch { listState.animateScrollToItem(row) } }
	}
}

private val HomeColumnRow.contentType: Int
	get() = when (this) {
		is HomeRowUi -> 0
		is HomeNotificationsRow -> 1
	}

/**
 * Whether the focus still has to be put into the rows after they arrive: the first time, and again only when the last
 * row went away with the focus and nothing outside took it over. A focus handed to the toolbar stays there when the
 * sections arrive later, the user may be moving in it by then. Plain field, only touched by effects.
 */
internal class HomeFirstFocus {
	var pending = true
		private set

	fun done() {
		pending = false
	}

	/** Moves the focus out of the rows with [fallback] as the last row goes away; returns whether it is there. */
	fun handOut(fallback: () -> Boolean): Boolean = fallback().also { landed -> pending = !landed }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun HomeRow(
	rowIndex: Int,
	row: HomeRowUi,
	gap: Int,
	actions: HomeRowActions,
	column: FocusMemory,
	memory: FocusMemory,
) {
	val keys = remember(row.entries) { row.entries.anchorKeys { it.model.key } }
	// A row coming back into view, or with the screen back from a details page, starts where it was left
	val rowState = remember(memory) {
		val position = memory.initialPosition(keys)
		LazyListState(LazyLayoutCacheWindow(CARDS_AHEAD, CARDS_BEHIND), position.index, position.offset)
	}
	val focus = rememberFocusAnchorHost(memory, rowState)
	memory.KeepScrollPosition(rowState, keys)
	// A refreshed row that lost the focused card hands the focus to its neighbour
	focus.FollowFocusOnRemoval(keys)
	val focusedIndex = remember { mutableIntStateOf(-1) }
	// Only strings captured by the cards' callbacks: a refreshed row (new row object) does not recompose its cards
	val rowKey = row.key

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
				contentPadding = PaddingValues(horizontal = RowPaddingStart, vertical = 8.dp),
				horizontalArrangement = Arrangement.spacedBy(gap.dp),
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
						focusScale = HOME_FOCUS_SCALE,
						onClick = { actions.onClick(rowIndex, index) },
						onFocused = {
							focusedIndex.intValue = index
							memory.anchor = FocusAnchor(cardKey, index)
							column.anchor = FocusAnchor(rowKey, rowIndex)
							actions.onFocused(rowIndex, index)
						},
						onMenu = { anchor -> actions.onMenu(rowIndex, index, anchor) },
						onPlay = { anchor -> actions.onPlay(rowIndex, index, anchor) },
						takesPlay = { actions.takesPlay(rowIndex, index) },
					)
				}
			}
		}
	}
}

/** The notifications above the sections, without a header as in leanback; same focus handling as a section row. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NotificationsRow(
	rowIndex: Int,
	row: HomeNotificationsRow,
	gap: Int,
	actions: HomeRowActions,
	column: FocusMemory,
	memory: FocusMemory,
) {
	val keys = remember(row.cards) { row.cards.anchorKeys { it.key } }
	val rowState = remember(memory) {
		val position = memory.initialPosition(keys)
		LazyListState(position.index, position.offset)
	}
	val focus = rememberFocusAnchorHost(memory, rowState)
	memory.KeepScrollPosition(rowState, keys)
	// A dismissed card hands the focus to the one now at its place
	focus.FollowFocusOnRemoval(keys)
	val rowKey = row.key

	CompositionLocalProvider(LocalBringIntoViewSpec provides CenterBringIntoViewSpec) {
		LazyRow(
			state = rowState,
			contentPadding = PaddingValues(horizontal = RowPaddingStart, vertical = 8.dp),
			horizontalArrangement = Arrangement.spacedBy(gap.dp),
			modifier = Modifier
				.focusAnchor(rowKey)
				.focusAnchorHost(focus, keys),
		) {
			itemsIndexed(row.cards, key = { _, card -> card.key }) { index, card ->
				HomeNotificationCard(
					card = card,
					onFocused = {
						memory.anchor = FocusAnchor(card.key, index)
						column.anchor = FocusAnchor(rowKey, rowIndex)
						actions.onNotificationFocused(rowIndex)
					},
					onClick = { actions.onNotificationClick(card) },
				)
			}
		}
	}
}
