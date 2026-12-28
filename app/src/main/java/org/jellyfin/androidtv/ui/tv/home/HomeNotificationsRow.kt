package org.jellyfin.androidtv.ui.tv.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.ui.tv.focus.FollowFocusOnRemoval
import org.jellyfin.androidtv.ui.tv.focus.KeepScrollPosition
import org.jellyfin.androidtv.ui.tv.focus.anchorKeys
import org.jellyfin.androidtv.ui.tv.focus.focusAnchor
import org.jellyfin.androidtv.ui.tv.focus.focusAnchorHost
import org.jellyfin.androidtv.ui.tv.focus.rememberFocusAnchorHost
import org.jellyfin.androidtv.ui.tv.list.CenterBringIntoViewSpec
import org.jellyfin.androidtv.ui.tv.rows.RowAlignTop
import org.jellyfin.androidtv.ui.tv.rows.RowPaddingStart
import org.jellyfin.androidtv.ui.tv.rows.TvRowScope

/** The notifications above the sections, without a header as in leanback; same focus handling as a row of cards. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvRowScope.HomeNotificationCards(
	row: HomeNotificationsRow,
	onFocused: (rowKey: String) -> Unit,
	onClick: (NotificationCard) -> Unit,
) {
	val rowScope = this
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
			// Below: the focused card grows, and must not cover the title of the next row. With the focus there nothing of this row
			// may show above its title
			contentPadding = PaddingValues(start = RowPaddingStart, top = 8.dp, end = RowPaddingStart, bottom = RowAlignTop),
			horizontalArrangement = Arrangement.spacedBy(gap.dp),
			modifier = Modifier
				.focusAnchor(rowKey)
				.focusAnchorHost(focus, keys),
		) {
			itemsIndexed(row.cards, key = { _, card -> card.key }) { index, card ->
				HomeNotificationCard(
					card = card,
					onFocused = {
						rowScope.focused(rowKey, card.key, index)
						onFocused(rowKey)
					},
					onClick = { onClick(card) },
				)
			}
		}
	}
}
