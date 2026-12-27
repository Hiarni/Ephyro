package org.jellyfin.androidtv.ui.tv.guide

import android.view.KeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.composable.RemoteImage
import org.jellyfin.androidtv.ui.tv.list.keyRepeatBrakeList
import org.jellyfin.androidtv.util.ImageHelper
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.androidtv.util.getTimeFormatter
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.compose.koinInject
import java.time.LocalDateTime

private val ChannelWidth = 160.dp
private val TimelineHeight = 30.dp
private val ChannelShape = RoundedCornerShape(5.dp)
private val LogoWidth = 52.dp
private val LogoHeight = 40.dp
private val MarkInset = 6.dp

/** The line at a time starts at this part of the height. */
private const val MARK_TOP = 0.6f

/** In minutes: less is no visible step. */
private const val SCROLL_THRESHOLD = 0.05f

/** What the keys of the guide do besides moving. */
interface GuideActions {
	/** OK on what is selected. */
	fun onClick()

	/** OK held down. */
	fun onLongClick()
	fun onMenu()
	fun onPlay()
}

/**
 * The channels with their programs under a timeline. The grid is one single focus target that moves its selection itself:
 * no program needs a node of its own, and the selection cannot get lost while programs load.
 */
@Composable
fun GuideGrid(state: GuideState, model: LiveTvGuideViewModel, actions: GuideActions, modifier: Modifier = Modifier, gridModifier: Modifier = Modifier) =
	// Time runs from left to right in every language
	CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
		val cursor = model.cursor
		val list = rememberLazyListState()
		val painter = rememberGuidePainter()
		val rowHeight = with(LocalDensity.current) { GuideRowHeight.roundToPx() }
		val scroll = remember { Animatable(0f) }
		val width = remember { mutableIntStateOf(0) }
		var focused by remember { mutableStateOf(false) }
		val shown by rememberUpdatedState(state)
		val scope = rememberCoroutineScope()

		FollowSelection({ shown }, cursor, scroll) { width.intValue / painter.minuteWidth }
		val rows = remember(list) { GuideRowScroller(list) }
		LaunchedEffect(rows, rowHeight) {
			var previous = -1
			snapshotFlow { Triple(cursor.row, shown.rows.size, list.layoutInfo.viewportEndOffset) }.collectLatest { (row, count, _) ->
				rows.show(row, count, rowHeight, animate = previous != -1)
				if (count > 0) previous = row
			}
		}
		LaunchedEffect(list, model) {
			snapshotFlow { list.layoutInfo.visibleItemsInfo.let { it.firstOrNull()?.index to it.lastOrNull()?.index } }.collect { (first, last) ->
				if (first != null && last != null) model.onVisible(first, last)
			}
		}

		Column(modifier = modifier) {
			Timeline(state.window, model, { scroll.value }, painter.minuteWidth)
			val context = LocalContext.current
			val name = stringResource(R.string.lbl_live_tv_guide)
			val selected by remember(model, state) { derivedStateOf { model.selected() } }
			LazyColumn(
				state = list,
				modifier = gridModifier
					.fillMaxSize()
					.onFocusChanged { focused = it.isFocused }
					.keyRepeatBrakeList(list::layoutInfo) { cursor.row }
					.guideKeys(model, actions, page = { list.layoutInfo.visibleItemsInfo.size - 1 })
					.focusable()
					.semantics {
						contentDescription = name
						stateDescription = selected?.let { it.describe(cursor.onChannel) { time -> context.getTimeFormatter().format(time) } }.orEmpty()
						onClick {
							actions.onClick()
							true
						}
					}
					.scrollable(
						state = rememberScrollableState { delta ->
							val max = (shown.window.minutes - width.intValue / painter.minuteWidth).coerceAtLeast(0f)
							scope.launch { scroll.snapTo((scroll.value - delta / painter.minuteWidth).coerceIn(0f, max)) }
							delta
						},
						orientation = Orientation.Horizontal,
					)
					.pointerInput(model, painter) {
						fun select(offset: Offset): Boolean {
							val row = (list.firstVisibleItemIndex * rowHeight + list.firstVisibleItemScrollOffset + offset.y).toInt() / rowHeight
							if (row !in shown.rows.indices) return false
							val time = offset.x - ChannelWidth.toPx()
							model.select(row, if (time < 0) null else (time / painter.minuteWidth + scroll.value).toInt())
							return true
						}
						detectTapGestures(
							onTap = { if (select(it)) actions.onClick() },
							onLongPress = { if (select(it)) actions.onLongClick() },
						)
					},
			) {
				// Without a key: in another order the list has to stay where it is, not follow the channel at its top
				itemsIndexed(state.rows, contentType = { _, _ -> 0 }) { index, row ->
					val selectedMinute = remember(index) { derivedStateOf { if (cursor.row == index && !cursor.onChannel) cursor.minute else -1 } }
					val onChannel by remember(index) { derivedStateOf { cursor.row == index && cursor.onChannel } }
					Row(modifier = Modifier.fillMaxWidth().height(GuideRowHeight)) {
						ChannelHeader(row.channel, selected = onChannel, focused = onChannel && focused)
						GuideCells(
							row = row,
							painter = painter,
							scroll = { scroll.value },
							selected = selectedMinute,
							focused = { focused },
							minute = model.minute,
							modifier = Modifier.weight(1f).fillMaxHeight().onSizeChanged { width.intValue = it.width },
						)
					}
				}
			}
		}
	}

private fun GuideSelection.describe(onChannel: Boolean, format: (LocalDateTime) -> String) = listOfNotNull(
	channel.name,
	program?.name.takeUnless { onChannel },
	"${format(start)}–${format(end)}".takeUnless { onChannel },
).joinToString(", ")

/** Keeps the selected program in sight; [scroll] is in minutes, like [width]. */
@Composable
private fun FollowSelection(state: () -> GuideState, cursor: GuideCursor, scroll: Animatable<Float, AnimationVector1D>, width: () -> Float) =
	LaunchedEffect(cursor, scroll) {
		var window: GuideWindow? = null
		var sideways = -1
		snapshotFlow {
			val shown = state()
			val row = shown.rows.getOrNull(cursor.row)
			FollowTarget(shown.window, row?.cells?.getOrNull(row.indexAt(cursor.minute)), cursor.minute, cursor.sideways, width())
		}.collectLatest { target ->
			if (target.width <= 0f) return@collectLatest
			val other = target.window != window
			window = target.window
			val to = guideScrollTarget(
				position = if (other) 0f else scroll.value,
				visible = target.width,
				cell = target.cell,
				minute = target.minute,
				// Counts until the program is there, it may still be loading
				sideways = target.sideways != sideways,
				minutes = target.window.minutes,
			)
			if (target.cell != null) sideways = target.sideways
			if (other) scroll.snapTo(to)
			else scroll.animateTo(to, spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = SCROLL_THRESHOLD))
		}
	}

private data class FollowTarget(val window: GuideWindow, val cell: GuideCell?, val minute: Int, val sideways: Int, val width: Float)

/** The keys of the guide; only a press that began here counts, the end of one that closed a window does not. */
@Composable
private fun Modifier.guideKeys(model: LiveTvGuideViewModel, actions: GuideActions, page: () -> Int): Modifier {
	val pressed = remember { mutableIntStateOf(0) }
	return onKeyEvent { event ->
		val key = event.nativeKeyEvent
		val down = key.action == KeyEvent.ACTION_DOWN
		val held = key.repeatCount > 0
		fun move(move: GuideMove) = if (down) model.move(move, held, page()) else true
		when (key.keyCode) {
			KeyEvent.KEYCODE_DPAD_UP -> move(GuideMove.UP)
			KeyEvent.KEYCODE_DPAD_DOWN -> move(GuideMove.DOWN)
			KeyEvent.KEYCODE_DPAD_LEFT -> move(GuideMove.LEFT)
			KeyEvent.KEYCODE_DPAD_RIGHT -> move(GuideMove.RIGHT)
			KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_CHANNEL_UP -> move(GuideMove.PAGE_UP)
			KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> move(GuideMove.PAGE_DOWN)
			KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
				when {
					down && !held -> pressed.intValue = key.keyCode
					pressed.intValue != key.keyCode -> Unit
					down -> {
						pressed.intValue = 0
						actions.onLongClick()
					}
					else -> {
						pressed.intValue = 0
						if (!key.isCanceled) actions.onClick()
					}
				}
				true
			}
			KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
				if (down && !held) pressed.intValue = key.keyCode
				if (!down && pressed.intValue == key.keyCode) {
					pressed.intValue = 0
					val menu = key.keyCode == KeyEvent.KEYCODE_MENU || key.keyCode == KeyEvent.KEYCODE_BUTTON_Y
					if (menu) actions.onMenu() else actions.onPlay()
				}
				true
			}
			else -> false
		}
	}
}

@Composable
private fun GuideCells(
	row: GuideRow,
	painter: GuidePainter,
	scroll: () -> Float,
	selected: State<Int>,
	focused: () -> Boolean,
	minute: State<Int>,
	modifier: Modifier,
) {
	val texts = remember(row.cells, painter) { arrayOfNulls<CellTexts>(row.cells?.size ?: 0) }
	Spacer(
		modifier = modifier.clipToBounds().drawBehind {
			with(painter) {
				if (row.cells == null) drawLoading() else drawCells(row, texts, scroll() * minuteWidth, selected.value, focused(), minute.value)
			}
		},
	)
}

@Composable
private fun ChannelHeader(channel: BaseItemDto, selected: Boolean, focused: Boolean) {
	val imageHelper = koinInject<ImageHelper>()
	val color = if (focused) EphyroColors.Background else EphyroColors.Text
	val background = when {
		focused -> EphyroColors.Accent
		selected -> EphyroColors.SurfaceHigh
		else -> EphyroColors.Surface
	}
	Row(
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(4.dp),
		modifier = Modifier
			.width(ChannelWidth)
			.fillMaxHeight()
			.padding(1.dp)
			.background(background, ChannelShape)
			.padding(horizontal = 6.dp),
	) {
		Column(modifier = Modifier.weight(1f)) {
			Text(text = channel.name.orEmpty(), color = color, fontSize = 14.sp, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
			Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
				channel.number?.let {
					Text(text = it, color = if (focused) color else EphyroColors.TextSecondary, fontSize = 12.sp, lineHeight = 14.sp, maxLines = 1)
				}
				if (channel.userData?.isFavorite == true) {
					Image(painterResource(R.drawable.ic_heart_red), stringResource(R.string.lbl_favorite), Modifier.size(11.dp))
				}
			}
		}
		val logo = remember(channel) { imageHelper.getPrimaryImageUrl(channel, null, ImageHelper.MAX_PRIMARY_IMAGE_HEIGHT) }
		Box(contentAlignment = Alignment.Center, modifier = Modifier.size(LogoWidth, LogoHeight)) { RemoteImage(url = logo) }
	}
}

/** The day of what is selected, and the times above the programs. */
@Composable
private fun Timeline(window: GuideWindow, model: LiveTvGuideViewModel, scroll: () -> Float, minuteWidth: Float) {
	val context = LocalContext.current
	val style = LocalTextStyle.current.copy(fontSize = 13.sp, color = EphyroColors.TextSecondary)
	val measurer = rememberTextMeasurer(cacheSize = 0)
	val marks = remember(window, style, measurer) {
		val format = context.getTimeFormatter()
		window.marks().map { it to measurer.measure(format.format(window.timeAt(it)), style) }
	}
	val day by remember(window, model) { derivedStateOf { window.timeAt(model.cursor.minute).toLocalDate() } }
	Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(TimelineHeight)) {
		Text(
			text = TimeUtils.getFriendlyDate(context, day.atStartOfDay()),
			fontSize = 14.sp,
			fontWeight = FontWeight.Medium,
			color = EphyroColors.Text,
			textAlign = TextAlign.Center,
			modifier = Modifier.width(ChannelWidth),
		)
		Spacer(
			modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds().drawBehind {
				val inset = MarkInset.toPx()
				for ((minute, text) in marks) {
					val x = (minute - scroll()) * minuteWidth
					if (x > size.width || x + inset + text.size.width < 0f) continue
					drawLine(EphyroColors.TextMuted, Offset(x + 1f, size.height * MARK_TOP), Offset(x + 1f, size.height))
					drawText(text, topLeft = Offset(x + inset, (size.height - text.size.height) / 2))
				}
			},
		)
	}
}
