package org.jellyfin.androidtv.ui.player.video

import android.view.KeyEvent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.model.ChapterItemInfo
import org.jellyfin.androidtv.preference.constant.PlayerChapterMarks
import org.jellyfin.androidtv.preference.constant.PlayerEndTime
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.sdk.model.extensions.ticks
import kotlin.math.roundToInt
import kotlin.time.Duration

private const val POSITION_UPDATE_MS = 500L

/** The played part of the bar, brighter than the accent of the menus: it lies on a moving picture. */
val PlayerProgressColor get() = EphyroColors.AccentLight

/** The bar of what is played: from the accent to the second colour of the app, which is always at the position [width]. */
fun playerProgressBrush(width: Float = Float.POSITIVE_INFINITY) =
	Brush.horizontalGradient(listOf(EphyroColors.Accent, EphyroColors.Second), startX = 0f, endX = width)
private val TrackColor = Color.White.copy(alpha = 0.24f)
private val BufferColor = Color.White.copy(alpha = 0.22f)
private val NotchColor get() = EphyroColors.Background

private val TimelineHeight = 18.dp
private val BarHeight = 4.dp
private val BarHeightFocused = 6.dp
internal val PreviewWidth = 240.dp
internal val PreviewHeight = 135.dp
private val PreviewShape = RoundedCornerShape(8.dp)

/** Where the video is. */
data class PlayerPosition(val active: Duration, val buffered: Duration, val duration: Duration)

/** Asks the player for its position twice a second, only while something shows it. */
@Composable
fun rememberPlayerPosition(session: PlayerSession): State<PlayerPosition> {
	fun read() = PlayerPosition(session.position, session.buffered, session.duration)
	val position = remember(session) { mutableStateOf(read()) }
	LaunchedEffect(session) {
		while (true) {
			position.value = read()
			delay(POSITION_UPDATE_MS)
		}
	}
	return position
}

/** Text with digits of one width, so nothing moves while the seconds run. */
@Composable
fun PlayerTimeText(text: String, modifier: Modifier = Modifier, color: Color = EphyroColors.Text) = Text(
	text = text,
	fontSize = 14.sp,
	color = color,
	maxLines = 1,
	style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
	modifier = modifier,
)

/** The times and the bar of a video. While [state] seeks they show where that goes, with the preview above. */
@Composable
@Suppress("LongParameterList")
fun PlayerTimeline(
	session: PlayerSession,
	state: PlayerControlState,
	chapters: List<ChapterItemInfo>,
	endsAt: String,
	focusRequester: FocusRequester,
	/** Null keeps the focus off the bar. */
	onFocused: (() -> Unit)?,
	onUp: () -> Boolean,
	preview: @Composable (PlayerSeek) -> Unit,
	modifier: Modifier = Modifier,
) {
	val position = rememberPlayerPosition(session)
	val shown = remember(position) { derivedStateOf { state.seek?.target ?: position.value.active } }
	val elapsedText by remember(position) { derivedStateOf { formatPosition(shown.value) } }
	val endText by remember(position, endsAt) {
		derivedStateOf {
			val duration = position.value.duration
			when (state.options.endTime) {
				PlayerEndTime.REMAINING -> formatRemaining(shown.value, duration)
				PlayerEndTime.TOTAL -> formatPosition(duration)
				PlayerEndTime.ENDS_AT -> endsAt
			}
		}
	}
	var focused by remember { mutableStateOf(false) }
	DisposableEffect(state) { onDispose { state.onSeekbarFocus(false) } }

	Column(modifier = modifier) {
		state.seek?.let { seek ->
			AboveKnob(fraction = { fraction(seek.target, position.value.duration) }) { preview(seek) }
		}
		Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
			PlayerTimeText(elapsedText)
			PlayerTimeText(endText, color = EphyroColors.TextSecondary)
		}
		val notches = remember(chapters) { chapters.map { it.startPositionTicks.ticks } }
		val description = stringResource(R.string.player_timeline)
		Box(
			modifier = Modifier
				.fillMaxWidth()
				.height(TimelineHeight)
				.semantics { contentDescription = description }
				.then(
					if (onFocused == null) Modifier else Modifier
						.focusRequester(focusRequester)
						.onFocusChanged {
							focused = it.isFocused
							state.onSeekbarFocus(it.isFocused)
							if (it.isFocused) onFocused()
						}
						.onKeyEvent { event ->
							val native = event.nativeKeyEvent
							native.keyCode == KeyEvent.KEYCODE_DPAD_UP && native.action == KeyEvent.ACTION_DOWN && onUp()
						}
						.focusable()
				)
				.drawBehind {
					val duration = position.value.duration
					val active = focused || state.seek != null
					val barHeight = (if (active) BarHeightFocused else BarHeight).toPx()
					val top = (size.height - barHeight) / 2
					val radius = CornerRadius(barHeight / 2)
					fun bar(color: Color, fraction: Float) =
						drawRoundRect(color, Offset(0f, top), Size(size.width * fraction, barHeight), radius)

					bar(TrackColor, 1f)
					bar(BufferColor, fraction(position.value.buffered, duration))
					val played = fraction(shown.value, duration)
					val playedWidth = size.width * played
					if (playedWidth > 0f) drawRoundRect(playerProgressBrush(playedWidth), Offset(0f, top), Size(playedWidth, barHeight), radius)
					if (state.options.chapterMarks != PlayerChapterMarks.OFF) for (start in notches) {
						if (start <= Duration.ZERO || start >= duration) continue
						val x = size.width * fraction(start, duration)
						drawRect(NotchColor, Offset(x - 1.dp.toPx(), top), Size(2.dp.toPx(), barHeight))
					}

					val center = Offset(size.width * played, size.height / 2)
					if (active) {
						drawCircle(EphyroColors.Text, KnobGlowOuter.toPx(), center, alpha = 0.14f)
						drawCircle(EphyroColors.Text, KnobGlowInner.toPx(), center, alpha = 0.26f)
					}
					drawCircle(EphyroColors.Text, (if (active) KnobFocused else Knob).toPx(), center)
				},
		)
	}
}

private val Knob = 5.dp
private val KnobFocused = 7.dp
private val KnobGlowInner = 11.dp
private val KnobGlowOuter = 16.dp

internal fun fraction(position: Duration, duration: Duration): Float =
	if (duration <= Duration.ZERO) 0f else (position / duration).toFloat().coerceIn(0f, 1f)

/** Lays [content] out centred over the point at [fraction] of the width, inside the edges, without taking any height. */
@Composable
private fun AboveKnob(fraction: () -> Float, content: @Composable () -> Unit) = Box(
	modifier = Modifier.layout { measurable, constraints ->
		val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
		layout(constraints.maxWidth, 0) {
			val x = (constraints.maxWidth * fraction()).roundToInt() - placeable.width / 2
			placeable.place(x.coerceIn(0, (constraints.maxWidth - placeable.width).coerceAtLeast(0)), -placeable.height)
		}
	},
) { content() }

/** Where a jump goes: the picture there, the chapter, the time and how far it is. */
@Composable
fun SeekPreview(seek: PlayerSeek, picture: Painter?, hasPictures: Boolean, chapter: String?) = Column(
	horizontalAlignment = Alignment.CenterHorizontally,
	verticalArrangement = Arrangement.spacedBy(4.dp),
	modifier = Modifier.padding(bottom = 8.dp),
) {
	if (hasPictures) Box(
		modifier = Modifier
			.size(PreviewWidth, PreviewHeight)
			.clip(PreviewShape)
			.background(EphyroColors.Surface)
			.border(1.dp, EphyroColors.Text.copy(alpha = 0.5f), PreviewShape),
	) {
		if (picture != null) Image(picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
	}
	if (!chapter.isNullOrBlank()) Text(
		text = chapter,
		fontSize = 13.sp,
		color = EphyroColors.TextSecondary,
		maxLines = 1,
		overflow = TextOverflow.Ellipsis,
		modifier = if (hasPictures) Modifier.width(PreviewWidth) else Modifier,
	)
	Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
		Text(
			text = formatPosition(seek.target),
			fontSize = 20.sp,
			fontWeight = FontWeight.Medium,
			color = EphyroColors.Text,
			style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
		)
		Text(
			text = formatOffset(seek.target - seek.origin),
			fontSize = 15.sp,
			color = PlayerProgressColor,
			style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
		)
	}
}
