package org.jellyfin.androidtv.ui.tv.tracks

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.tv.header.paddedTextStyle
import org.jellyfin.androidtv.ui.tv.details.DETAIL_HEADER
import org.jellyfin.androidtv.ui.tv.details.DetailAnchors
import org.jellyfin.androidtv.ui.tv.details.DetailHeader
import org.jellyfin.androidtv.ui.tv.details.DetailHeaderActions
import org.jellyfin.androidtv.ui.tv.details.DetailHeaderRow
import org.jellyfin.androidtv.ui.tv.focus.FocusAnchor
import org.jellyfin.androidtv.ui.tv.focus.FocusAnchorHost
import org.jellyfin.androidtv.ui.tv.focus.FollowFocusOnRemoval
import org.jellyfin.androidtv.ui.tv.focus.FocusMemory
import org.jellyfin.androidtv.ui.tv.focus.KeepScrollPosition
import org.jellyfin.androidtv.ui.tv.focus.RestoreFocusOnResume
import org.jellyfin.androidtv.ui.tv.focus.anchorKeys
import org.jellyfin.androidtv.ui.tv.focus.focusAnchor
import org.jellyfin.androidtv.ui.tv.focus.focusAnchorHost
import org.jellyfin.androidtv.ui.tv.focus.rememberFocusAnchorHost
import org.jellyfin.androidtv.ui.tv.list.CenterBringIntoViewSpec
import org.jellyfin.androidtv.ui.tv.list.keyRepeatBrakeList
import org.jellyfin.androidtv.ui.tv.menu.TvItemMenu
import org.jellyfin.androidtv.ui.tv.menu.TvItemMenus
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchor
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import org.jellyfin.androidtv.ui.tv.menu.itemMenuKeyGuard
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.androidtv.util.sdk.getFullName
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.extensions.ticks
import java.util.UUID

// Sizes of the old layouts (fragment_item_list.xml, item_row.xml)
private val ListMargin = 125.dp
private val ListTop = 20.dp
private val ListBottom = 40.dp
private val RowPadding = 10.dp
private val NumberSize = 30.dp
private val TextStart = 20.dp
private val RowShape = RoundedCornerShape(16.dp)
private val MovingShift = 14.dp

/** Lines composed ahead of the screen and kept behind it. */
private val LinesAhead = 240.dp
private val LinesBehind = 120.dp

/** The song that plays, written by the screen's listener and read only by the lines it is about. */
@Stable
class PlayingTrack {
	var id by mutableStateOf<UUID?>(null)

	/** Where it is in the queue. */
	var index by mutableIntStateOf(-1)

	/** In whole seconds: the player reports ten times as often. */
	var seconds by mutableLongStateOf(0L)
}

@Stable
interface TrackActions {
	fun onMenu(track: Track, anchor: TvMenuAnchorSource)

	/** Whether PLAY on a line belongs to the list; it goes to the player while there is music, playing or paused. */
	val takesPlay: Boolean

	/** For the line that is being moved. */
	fun onMove(lines: Int)
	fun onDrop()
	fun onCancelMove()
}

/** What the list remembers besides the focus memory of the screen. */
@Stable
class TrackListFocus {
	/** 0 is the header. */
	val index = mutableIntStateOf(0)
	val requester = FocusRequester()
}

/** Lets the header stand at the very top and keeps the lines in the middle of the screen. */
@OptIn(ExperimentalFoundationApi::class)
private class TrackScroll(private val list: LazyListState, private val focus: TrackListFocus) : BringIntoViewSpec {
	@Suppress("DEPRECATION")
	override val scrollAnimationSpec = CenterBringIntoViewSpec.scrollAnimationSpec

	override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
		if (focus.index.intValue > 0) trackScrollDistance(offset, containerSize)
		else if (list.firstVisibleItemIndex == 0) -list.firstVisibleItemScrollOffset.toFloat()
		else -containerSize
}

/** The header of an album or playlist and below it one line per title. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun TrackListScreen(
	header: DetailHeaderRow,
	headerFocus: FocusAnchorHost,
	headerActions: DetailHeaderActions,
	anchors: DetailAnchors,
	tracks: List<Track>,
	/** The key of the line that is being moved: up and down move it. */
	moving: String?,
	playing: PlayingTrack,
	memory: FocusMemory,
	focus: TrackListFocus,
	menus: TvItemMenus,
	actions: TrackActions,
	modifier: Modifier = Modifier,
) {
	val keys = remember(tracks) { (listOf(DETAIL_HEADER) + tracks.map { it.key }).anchorKeys { it } }
	val listState = remember(memory) {
		val position = memory.initialPosition(keys)
		LazyListState(LazyLayoutCacheWindow(LinesAhead, LinesBehind), position.index, position.offset)
	}
	val host = rememberFocusAnchorHost(memory, listState)
	memory.KeepScrollPosition(listState, keys)
	host.FollowFocusOnRemoval(keys)
	host.RestoreFocusOnResume(keys)
	val scope = rememberCoroutineScope()

	BackHandler(enabled = moving != null) { actions.onCancelMove() }
	val movingKeys = remember(actions) { MovingKeys(actions) }
	LaunchedEffect(moving, tracks) {
		val index = tracks.indexOfFirst { it.key == moving }
		if (index < 0) return@LaunchedEffect
		// The focus goes along with the line, but does not say so
		memory.anchor = FocusAnchor(tracks[index].key, index + 1)
		focus.index.intValue = index + 1
		withFrameNanos { }
		val layout = listState.layoutInfo
		val line = layout.visibleItemsInfo.firstOrNull { it.key == moving }
		if (line == null) listState.scrollToItem(index + 1)
		else listState.animateScrollBy(trackScrollDistance(line.offset.toFloat(), layout.viewportSize.height.toFloat()))
	}

	Box(modifier = modifier.itemMenuKeyGuard(menus).onPreviewKeyEvent { moving != null && movingKeys.onKey(it.nativeKeyEvent) }) {
		CompositionLocalProvider(LocalBringIntoViewSpec provides remember(listState, focus) { TrackScroll(listState, focus) }) {
			LazyColumn(
				state = listState,
				contentPadding = PaddingValues(bottom = ListBottom),
				modifier = Modifier
					.focusRequester(focus.requester)
					.focusAnchorHost(host, keys)
					.focusGroup()
					.keyRepeatBrakeList(
						layoutInfo = { listState.layoutInfo },
						focusedIndex = { focus.index.intValue },
					),
			) {
				item(DETAIL_HEADER, contentType = 0) {
					Box(modifier = Modifier.padding(bottom = ListTop)) { DetailHeader(header, headerFocus, anchors, headerActions) }
				}
				itemsIndexed(tracks, key = { _, track -> track.key }, contentType = { _, _ -> 1 }) { index, track ->
					TrackLine(
						number = index + 1,
						track = track,
						playing = playing,
						isPlayingLine = { playingTrack(tracks, playing.id, playing.index)?.key == track.key },
						moving = track.key == moving,
						actions = actions,
						modifier = Modifier
							.focusAnchor(track.key)
							.onFocusChanged {
								if (!it.isFocused) return@onFocusChanged
								memory.anchor = FocusAnchor(track.key, index + 1)
								focus.index.intValue = index + 1
							},
					)
				}
			}
		}
	}

	LaunchedEffect(host) {
		focus.index.intValue = memory.focusedIndex(keys).coerceAtLeast(0)
		host.restoreFocus(keys)
	}

	TvItemMenu(menus, onClosed = { scope.launch { host.restoreFocus(keys) } })
}

@Composable
private fun TrackLine(
	number: Int,
	track: Track,
	playing: PlayingTrack,
	/** For a list with this song twice. */
	isPlayingLine: () -> Boolean,
	moving: Boolean,
	actions: TrackActions,
	modifier: Modifier,
) {
	val context = LocalContext.current
	val text = remember(track.item) { TrackText.of(track.item) { it.getFullName(context) } }
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val color = if (focused) JellyfinTheme.colorScheme.onButtonFocused else JellyfinTheme.colorScheme.onButton
	val isPlaying = playing.id == track.item.id && isPlayingLine()
	val place = remember { TrackPlace() }
	val pressed = remember { PressedKey() }
	val openMenu = { actions.onMenu(track, place) }

	Row(
		verticalAlignment = Alignment.CenterVertically,
		modifier = modifier
			.fillMaxWidth()
			// Lifted: a step to the side of the others
			.padding(start = if (moving) ListMargin + MovingShift else ListMargin, end = if (moving) ListMargin - MovingShift else ListMargin)
			.onGloballyPositioned { place.coordinates = it }
			.trackKeys(actions, pressed, openMenu)
			.focusProperties {
				left = FocusRequester.Cancel
				right = FocusRequester.Cancel
			}
			.clickable(interactionSource, indication = null, onClick = openMenu)
			.background(if (focused) JellyfinTheme.colorScheme.buttonFocused else Color.Transparent, RowShape)
			.padding(RowPadding),
	) {
		Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(start = RowPadding).size(NumberSize)) {
			if (isPlaying) Icon(
				imageVector = ImageVector.vectorResource(R.drawable.ic_play),
				contentDescription = stringResource(R.string.lbl_play),
				tint = color,
				modifier = Modifier.size(NumberSize),
			)
			else TrackLabel(number.toString(), color, 16.sp)
		}
		Column(modifier = Modifier.weight(1f).padding(start = TextStart, end = RowPadding)) {
			TrackLabel(text.title, color, 16.sp)
			text.subtitle?.let { TrackLabel(it, color, 12.sp) }
		}
		if (text.watched) Icon(
			imageVector = ImageVector.vectorResource(R.drawable.ic_check),
			contentDescription = stringResource(R.string.lbl_watched),
			tint = color,
			modifier = Modifier.padding(end = RowPadding).size(WatchedSize),
		)
		if (moving) TrackLabel(stringResource(R.string.playlist_move_hint), color, 14.sp)
		else TrackTime(track.item, playing.takeIf { isPlaying }, color)
	}
}

private val WatchedSize: Dp = 20.dp

/** The length, on the line that plays with the position in front. Of its own, so a second that passes redraws only this. */
@Composable
private fun TrackTime(item: BaseItemDto, playing: PlayingTrack?, color: Color) {
	val length = remember(item.runTimeTicks) { TimeUtils.formatMillis(item.runTimeTicks?.ticks?.inWholeMilliseconds ?: 0) }
	val text = if (playing == null) length else "${TimeUtils.formatMillis(playing.seconds * MILLIS)} / $length"
	TrackLabel(text, color, 16.sp)
}

private const val MILLIS = 1_000L

@Composable
private fun TrackLabel(text: String, color: Color, size: TextUnit) = Text(
	text = text,
	fontSize = size,
	fontFamily = FontFamily.SansSerif,
	color = color,
	maxLines = 1,
	overflow = TextOverflow.Ellipsis,
	style = paddedTextStyle(),
)

/** Where a line is; its menu opens at the end of it. Plain field, read only when the menu opens. */
private class TrackPlace : TvMenuAnchorSource {
	var coordinates: LayoutCoordinates? = null

	override fun measure(): TvMenuAnchor? = coordinates?.takeIf { it.isAttached }?.boundsInWindow()
		?.let { TvMenuAnchor(it.right - it.width * MENU_FROM_END, it.top, it.right - it.width * MENU_FROM_END, it.bottom, zoom = 1f) }
}

/** The menu lies over the end of the line, so number and name stay in view. */
private const val MENU_FROM_END = 0.45f

/**
 * MENU, Y and, as long as no music plays, PLAY open the menu of the line. On release, and only if the press was here too:
 * the release of the key that closed the menu arrives here as well.
 */
private fun Modifier.trackKeys(actions: TrackActions, pressed: PressedKey, openMenu: () -> Unit): Modifier =
	onKeyEvent { event ->
		val native = event.nativeKeyEvent
		val opens = when (native.keyCode) {
			KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BUTTON_Y -> true
			KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> actions.takesPlay
			else -> false
		}
		if (!opens) return@onKeyEvent false
		if (native.action == KeyEvent.ACTION_DOWN) {
			pressed.code = native.keyCode
		} else if (pressed.code == native.keyCode) {
			pressed.code = 0
			openMenu()
		}
		true
	}

/** The key that went down on a line; outlives a redraw of the line. */
private class PressedKey {
	var code = 0
}

/** The keys while a line is moved: up and down move it, OK leaves it there. Nothing else may leave the line but Back. */
private class MovingKeys(private val actions: TrackActions) {
	private var confirmPressed = false

	fun onKey(event: KeyEvent): Boolean {
		val down = event.action == KeyEvent.ACTION_DOWN
		when (event.keyCode) {
			KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> return false
			KeyEvent.KEYCODE_DPAD_UP -> if (down) actions.onMove(-1)
			KeyEvent.KEYCODE_DPAD_DOWN -> if (down) actions.onMove(1)
			KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
				if (down) {
					// The rest of the press that picked "move" does not count
					if (event.repeatCount == 0) confirmPressed = true
				} else if (confirmPressed) {
					confirmPressed = false
					actions.onDrop()
				}
		}
		return true
	}
}
