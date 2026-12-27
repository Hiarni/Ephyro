package org.jellyfin.androidtv.ui.tv.details

import android.view.KeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowTitle
import org.jellyfin.androidtv.ui.tv.focus.FocusAnchor
import org.jellyfin.androidtv.ui.tv.focus.FollowFocusOnRemoval
import org.jellyfin.androidtv.ui.tv.focus.KeepScrollPosition
import org.jellyfin.androidtv.ui.tv.focus.anchorKeys
import org.jellyfin.androidtv.ui.tv.focus.focusAnchor
import org.jellyfin.androidtv.ui.tv.focus.focusAnchorHost
import org.jellyfin.androidtv.ui.tv.focus.rememberFocusAnchorHost
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchor
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import org.jellyfin.androidtv.ui.tv.list.CenterBringIntoViewSpec
import org.jellyfin.androidtv.ui.tv.rows.RowPaddingStart
import org.jellyfin.androidtv.ui.tv.rows.TvRowScope

private val TabHeight = 36.dp
private val TabPadding = 14.dp
private val LineHeight = 3.dp

@Stable
interface DetailTabActions {
	/** The focus came to [tab]. */
	fun onFocused(tab: DetailTab)

	/** The way leads down from [tab] before it opened: it does at once. */
	fun onOpen(tab: DetailTab)

	/** MENU, Y or a long press of OK. */
	fun onMenu(tab: DetailTab, anchor: TvMenuAnchorSource)

	/** PLAY was released. */
	fun onPlay(tab: DetailTab, anchor: TvMenuAnchorSource)
}

/** The seasons of a series, and beside them extras, cast and similar titles. The focus opens a tab, OK goes down to it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvRowScope.DetailTabStrip(row: DetailTabsRow, requester: FocusRequester, actions: DetailTabActions) {
	val keys = remember(row.tabs) { row.tabs.anchorKeys { it.key } }
	val state = remember(memory) {
		val position = memory.initialPosition(keys)
		LazyListState(position.index, position.offset)
	}
	val focus = rememberFocusAnchorHost(memory, state)
	memory.KeepScrollPosition(state, keys)
	focus.FollowFocusOnRemoval(keys)
	val rowScope = this
	val focusManager = LocalFocusManager.current
	var focusedTab by remember { mutableStateOf<DetailTab?>(null) }
	// The tab whose row the focus goes down to as soon as it is there
	var downTo by remember { mutableStateOf<String?>(null) }
	LaunchedEffect(downTo, row.selected, row.opened) {
		if (downTo == null || row.selected != downTo || !row.opened) return@LaunchedEffect
		// The new row has its place with the next frame
		withFrameNanos { }
		downTo = null
		if (focus.hasFocus) focusManager.moveFocus(FocusDirection.Down)
	}

	// Coming from the buttons or the episodes the focus lands on the open tab, wherever it was before
	LaunchedEffect(row.selected, keys) {
		val index = row.tabs.indexOfFirst { it.key == row.selected }
		if (index < 0 || focus.hasFocus) return@LaunchedEffect
		memory.anchor = FocusAnchor(row.selected, index)
		if (state.layoutInfo.visibleItemsInfo.none { it.index == index }) state.scrollToItem(index)
	}

	CompositionLocalProvider(LocalBringIntoViewSpec provides CenterBringIntoViewSpec) {
		LazyRow(
			state = state,
			// The names stand below the title of the page, the field of the focus reaches out
			contentPadding = PaddingValues(horizontal = RowPaddingStart - TabPadding),
			horizontalArrangement = Arrangement.spacedBy(6.dp),
			modifier = Modifier
				.fillMaxWidth()
				.padding(top = 4.dp)
				.focusRequester(requester)
				.focusAnchor(row.key)
				// Past the last tab the search would go on to a card further right in the row below
				.focusProperties {
					onExit = {
						val direction = requestedFocusDirection
						val tab = focusedTab
						if (direction == FocusDirection.Left || direction == FocusDirection.Right) cancelFocusChange()
						// The row below still belongs to the tab before and would go away under the focus
						else if (direction == FocusDirection.Down && tab != null && tab.key != row.selected) {
							cancelFocusChange()
							downTo = tab.key
							actions.onOpen(tab)
						}
					}
				}
				.focusAnchorHost(focus, keys)
				.focusGroup(),
		) {
			itemsIndexed(row.tabs, key = { _, tab -> tab.key }) { index, tab ->
				TabView(
					tab = tab,
					selected = tab.key == row.selected,
					onFocused = {
						rowScope.focused(row.key, tab.key, index)
						focusedTab = tab
						downTo = null
						actions.onFocused(tab)
					},
					onClick = { focusManager.moveFocus(FocusDirection.Down) },
					onMenu = { actions.onMenu(tab, it) },
					onPlay = { actions.onPlay(tab, it) },
				)
			}
		}
	}
}

@Composable
private fun DetailTab.title(): String = when (val title = spec.title) {
	is BrowseRowTitle.Text -> title.text
	is BrowseRowTitle.Resource -> stringResource(title.id)
	is BrowseRowTitle.Day -> ""
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TabView(
	tab: DetailTab,
	selected: Boolean,
	onFocused: () -> Unit,
	onClick: () -> Unit,
	onMenu: (TvMenuAnchorSource) -> Unit,
	onPlay: (TvMenuAnchorSource) -> Unit,
) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val place = remember { TabPlace() }
	val content = when {
		focused -> JellyfinTheme.colorScheme.onButtonFocused
		selected -> EphyroColors.Text
		else -> EphyroColors.TextSecondary
	}
	Column(
		horizontalAlignment = Alignment.CenterHorizontally,
		modifier = Modifier
			.width(IntrinsicSize.Max)
			.focusAnchor(tab.key)
			.onGloballyPositioned { place.coordinates = it }
			.onFocusChanged { if (it.isFocused) onFocused() }
			.onKeyEvent { event -> tabKey(event.nativeKeyEvent, place, onMenu, onPlay) }
			.combinedClickable(
				interactionSource = interactionSource,
				indication = null,
				role = Role.Tab,
				onLongClick = { onMenu(place) },
				onClick = onClick,
			)
			.semantics { this.selected = selected },
	) {
		Row(
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(6.dp),
			modifier = Modifier
				.height(TabHeight)
				.background(if (focused) JellyfinTheme.colorScheme.buttonFocused else Color.Transparent, CircleShape)
				.padding(horizontal = TabPadding),
		) {
			Text(
				text = tab.title(),
				fontSize = 16.sp,
				fontFamily = FontFamily.SansSerif,
				fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
				color = content,
				maxLines = 1,
			)
			if (tab.done) Icon(
				imageVector = ImageVector.vectorResource(R.drawable.ic_check),
				contentDescription = stringResource(R.string.lbl_watched),
				tint = if (focused) content else EphyroColors.Accent,
				modifier = Modifier.size(14.dp),
			)
		}
		// The line keeps its place, so nothing moves when another tab opens
		Box(
			modifier = Modifier
				.padding(top = 3.dp, start = TabPadding, end = TabPadding)
				.fillMaxWidth()
				.height(LineHeight)
				.background(if (selected) EphyroColors.Accent else Color.Transparent, CircleShape),
		)
	}
}

private fun tabKey(
	event: KeyEvent,
	place: TabPlace,
	onMenu: (TvMenuAnchorSource) -> Unit,
	onPlay: (TvMenuAnchorSource) -> Unit,
): Boolean {
	val released = event.action == KeyEvent.ACTION_UP
	when (event.keyCode) {
		KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BUTTON_Y -> if (released) onMenu(place)
		KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> if (released) onPlay(place)
		else -> return false
	}
	return true
}

/** Where a tab is, for its menu. */
private class TabPlace : TvMenuAnchorSource {
	var coordinates: LayoutCoordinates? = null

	override fun measure(): TvMenuAnchor? = coordinates?.takeIf { it.isAttached }?.boundsInWindow()
		?.let { TvMenuAnchor(it.left, it.top, it.right, it.bottom, zoom = 1f) }
}
