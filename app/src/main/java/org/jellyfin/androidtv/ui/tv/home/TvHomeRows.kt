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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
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
import org.jellyfin.androidtv.ui.tv.list.CenterBringIntoViewSpec
import org.jellyfin.androidtv.ui.tv.list.keyRepeatBrakeList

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
private const val FOCUS_ATTEMPTS = 20

/** The column never scrolls by itself: it moves the selected row to its place when the row changes. */
@OptIn(ExperimentalFoundationApi::class)
private val NoBringIntoViewSpec = object : BringIntoViewSpec {
	override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

class HomeRowActions(
	val onFocused: (row: Int, index: Int) -> Unit,
	val onClick: (row: Int, index: Int) -> Unit,
	val onMenu: (row: Int, index: Int) -> Unit,
	val onPlay: (row: Int, index: Int) -> Boolean,
)

/**
 * The rows of the home screen in Compose: one lazy column of lazy rows of [TvCard]s. Moving the focus changes the
 * selected row index (scrolls the column) and nothing else of the screen.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun TvHomeRows(
	rows: List<HomeRowUi>,
	focusedRow: MutableIntState,
	gap: Int,
	actions: HomeRowActions,
	focusRequester: FocusRequester,
	modifier: Modifier = Modifier,
	listState: LazyListState = rememberLazyListState(LazyLayoutCacheWindow(ROWS_AHEAD, ROWS_BEHIND)),
) {
	val scope = rememberCoroutineScope()
	val firstCard = remember { FocusRequester() }
	val hasFocus = remember { mutableStateOf(false) }
	// Until a key is pressed in the rows the first row is the start, as in leanback, also when rows arrive above the
	// one focused first (the recently added rows load after resume and next up)
	val moved = remember { mutableStateOf(false) }

	BoxWithConstraints(modifier = modifier) {
		val viewport = maxHeight
		CompositionLocalProvider(LocalBringIntoViewSpec provides NoBringIntoViewSpec) {
			LazyColumn(
				state = listState,
				// Room above for the selected row and below so the last row can move up to the same place
				contentPadding = PaddingValues(top = RowAlignTop, bottom = viewport),
				modifier = Modifier
					.focusRequester(focusRequester)
					.onFocusChanged { hasFocus.value = it.hasFocus }
					.onPreviewKeyEvent { event ->
						if (event.type == KeyEventType.KeyDown) moved.value = true
						false
					}
					.focusRestorer(firstCard)
					.keyRepeatBrakeList(
						layoutInfo = { listState.layoutInfo },
						focusedIndex = { focusedRow.intValue },
					),
			) {
				itemsIndexed(rows, key = { _, row -> row.key }, contentType = { _, _ -> 0 }) { rowIndex, row ->
					HomeRow(
						rowIndex = rowIndex,
						row = row,
						gap = gap,
						actions = actions,
						requester = if (rowIndex == 0) firstCard else null,
					)
				}
			}
		}
	}

	// The rows arrive after the screen: focus the first card once they are there, unless something already has the focus
	LaunchedEffect(rows.isNotEmpty()) {
		if (rows.isEmpty()) return@LaunchedEffect
		repeat(FOCUS_ATTEMPTS) {
			withFrameNanos { }
			if (hasFocus.value) return@LaunchedEffect
			runCatching { firstCard.requestFocus() }
		}
	}

	// Rows arrived above the focused one before anything was pressed: back to the top
	LaunchedEffect(rows.firstOrNull()?.key) {
		if (rows.isEmpty() || moved.value || !hasFocus.value || listState.firstVisibleItemIndex == 0) return@LaunchedEffect
		listState.scrollToItem(0)
		repeat(FOCUS_ATTEMPTS) {
			withFrameNanos { }
			if (moved.value) return@LaunchedEffect
			if (runCatching { firstCard.requestFocus() }.isSuccess) return@LaunchedEffect
		}
	}

	// The selected row moves to its place below the header
	LaunchedEffect(listState) {
		snapshotFlow { focusedRow.intValue }
			.filter { it >= 0 }
			.distinctUntilChanged()
			.collect { row -> scope.launch { listState.animateScrollToItem(row) } }
	}
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
private fun HomeRow(
	rowIndex: Int,
	row: HomeRowUi,
	gap: Int,
	actions: HomeRowActions,
	requester: FocusRequester?,
) {
	val rowState = rememberLazyListState(LazyLayoutCacheWindow(CARDS_AHEAD, CARDS_BEHIND))
	val focusedIndex = remember { androidx.compose.runtime.mutableIntStateOf(-1) }
	val rowFirst = remember { FocusRequester() }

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
				modifier = Modifier
					.then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
					.focusRestorer(rowFirst)
					.keyRepeatBrakeList(
						layoutInfo = { rowState.layoutInfo },
						focusedIndex = { focusedIndex.intValue },
					),
			) {
				itemsIndexed(row.entries, key = { _, entry -> entry.model.key }, contentType = { _, _ -> 0 }) { index, entry ->
					TvCard(
						model = entry.model,
						focusScale = HOME_FOCUS_SCALE,
						onClick = { actions.onClick(rowIndex, index) },
						onFocused = {
							focusedIndex.intValue = index
							actions.onFocused(rowIndex, index)
						},
						onMenu = { actions.onMenu(rowIndex, index) },
						onPlay = { actions.onPlay(rowIndex, index) },
						modifier = if (index == 0) Modifier.focusRequester(rowFirst) else Modifier,
					)
				}
			}
		}
	}
}
