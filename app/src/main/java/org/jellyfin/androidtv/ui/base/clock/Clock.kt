package org.jellyfin.androidtv.ui.base.clock

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.preference.constant.ClockStyle
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.composable.rememberTimeState
import org.koin.compose.koinInject
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** The height of the bars a clock stands in: a taller clock reaches over it evenly, up to [ClockMaxHeight]. */
private val ClockSlot = 41.dp

/** As high as a clock gets in a header, whatever its size: the bars start 20 dp below the edge of the screen. */
private val ClockMaxHeight = 80.dp

private val DateGap = 3.dp
private val RingSize = 62.dp
private val RingStroke = 3.dp
private val AnalogSize = 56.dp

/** The digits always have the same width, so nothing moves with them. */
private const val TABULAR = "tnum"

private const val PERCENT = 100f
private const val QUARTERS = 4

/** The clock of the screens and the player, in the look chosen for the app. */
@Composable
fun HeaderClock(modifier: Modifier = Modifier, shadow: Boolean = false) {
	val look by koinInject<ClockSettings>().look(ClockPlace.APP)
	Clock(look = look, maxHeight = ClockMaxHeight, shadow = shadow, modifier = modifier.clockSlot())
}

/** Takes no more than the height of the bar, so a tall clock does not push what is next to it. */
private fun Modifier.clockSlot() = layout { measurable, constraints ->
	val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = ClockMaxHeight.roundToPx()))
	val height = placeable.height.coerceAtMost(ClockSlot.roundToPx())
	layout(placeable.width, height) { placeable.place(0, (height - placeable.height) / 2) }
}

/** A running clock in the given [look], made smaller where it would be higher than [maxHeight]. */
@Composable
fun Clock(look: ClockLook, modifier: Modifier = Modifier, maxHeight: Dp = Dp.Infinity, shadow: Boolean = false) {
	val time by rememberTimeState(if (look.seconds) 1.seconds else 1.minutes, look) { context, now -> context.clockTime(look, now) }
	ClockFace(look, time, modifier, maxHeight, shadow)
}

/** About how high a clock of 100 % is. */
private fun nominalHeight(look: ClockLook): Dp {
	val face = when (look.style) {
		ClockStyle.PLAIN -> 24.dp
		ClockStyle.THIN -> 36.dp
		ClockStyle.BOLD -> 31.dp
		ClockStyle.PILL -> 31.dp
		ClockStyle.STACKED -> 52.dp
		ClockStyle.RING -> RingSize
		ClockStyle.ANALOG -> AnalogSize
		ClockStyle.DOTS -> 29.dp
	}
	return if (look.date) face + DateGap + 15.dp else face
}

/** The scale of the chosen size, less where the clock would not fit into [maxHeight]. */
internal fun clockScale(look: ClockLook, maxHeight: Dp): Float = minOf(look.size / PERCENT, maxHeight / nominalHeight(look))

@Composable
private fun ClockFace(look: ClockLook, time: ClockTime, modifier: Modifier, maxHeight: Dp, shadow: Boolean) {
	val scale = clockScale(look, maxHeight)
	val color = look.drawColor
	val spoken = buildString {
		append(time.hourText).append(':').append(time.minuteText)
		if (time.date.isNotEmpty()) append(", ").append(time.date)
	}

	Column(
		horizontalAlignment = Alignment.CenterHorizontally,
		modifier = modifier.clearAndSetSemantics { contentDescription = spoken },
	) {
		when (look.style) {
			ClockStyle.PLAIN -> Digits(look, time, 20.sp * scale, FontWeight.Normal, shadow)
			ClockStyle.THIN -> Digits(look, time, 30.sp * scale, FontWeight.Thin, shadow, letterSpacing = 1.sp * scale)
			ClockStyle.BOLD -> Digits(look, time, 26.sp * scale, FontWeight.Medium, shadow)
			ClockStyle.PILL -> Box(
				modifier = Modifier
					.background(EphyroColors.Surface, CircleShape)
					.border(1.dp, color, CircleShape)
					.padding(horizontal = 14.dp * scale, vertical = 5.dp * scale),
			) {
				Digits(look, time, 17.sp * scale, FontWeight.Medium, shadow = false)
			}

			ClockStyle.STACKED -> {
				ClockText(time.hourText, 24.sp * scale, FontWeight.Medium, color, shadow)
				val below = if (look.seconds) "${time.minuteText}:${time.secondText}" else time.minuteText
				ClockText(below, 24.sp * scale, FontWeight.Normal, EphyroColors.Accent, shadow)
			}

			ClockStyle.RING -> Box(contentAlignment = Alignment.Center) {
				Canvas(modifier = Modifier.size(RingSize * scale)) { ring(time.hourProgress(look.seconds), RingStroke * scale) }
				Digits(look, time, (if (look.seconds) 11.sp else 15.sp) * scale, FontWeight.Medium, shadow)
			}

			ClockStyle.ANALOG -> Canvas(modifier = Modifier.size(AnalogSize * scale)) { dial(time, look.seconds, color) }
			ClockStyle.DOTS -> DotDigits(look, time, 24.sp * scale, shadow, letterSpacing = 2.sp * scale)
		}

		if (time.date.isNotEmpty()) {
			ClockText(
				text = time.date,
				size = 12.sp * scale,
				weight = FontWeight.Normal,
				color = EphyroColors.TextSecondary,
				shadow = shadow,
				modifier = Modifier.padding(top = DateGap * scale),
			)
		}
	}
}

private val ClockShadow = Shadow(color = Color.Black, blurRadius = 4f)

@Composable
private fun clockTextStyle(shadow: Boolean) =
	LocalTextStyle.current.copy(fontFeatureSettings = TABULAR, shadow = if (shadow) ClockShadow else null)

@Composable
private fun ClockText(
	text: String,
	size: TextUnit,
	weight: FontWeight,
	color: Color,
	shadow: Boolean,
	modifier: Modifier = Modifier,
	letterSpacing: TextUnit = TextUnit.Unspecified,
) = Text(
	text = text,
	fontSize = size,
	lineHeight = size * 1.1f,
	fontWeight = weight,
	fontFamily = FontFamily.SansSerif,
	letterSpacing = letterSpacing,
	color = color,
	maxLines = 1,
	softWrap = false,
	style = clockTextStyle(shadow),
	modifier = modifier,
)

@Composable
private fun Digits(
	look: ClockLook,
	time: ClockTime,
	size: TextUnit,
	weight: FontWeight,
	shadow: Boolean,
	letterSpacing: TextUnit = TextUnit.Unspecified,
) = ClockText(
	text = if (look.seconds) "${time.hourText}:${time.minuteText}:${time.secondText}" else "${time.hourText}:${time.minuteText}",
	size = size,
	weight = weight,
	color = look.drawColor,
	shadow = shadow,
	letterSpacing = letterSpacing,
)

@Composable
private fun DotDigits(look: ClockLook, time: ClockTime, size: TextUnit, shadow: Boolean, letterSpacing: TextUnit) = Text(
	text = buildAnnotatedString {
		val dot = SpanStyle(color = EphyroColors.Accent)
		append(time.hourText)
		withStyle(dot) { append('·') }
		append(time.minuteText)
		if (look.seconds) {
			withStyle(dot) { append('·') }
			append(time.secondText)
		}
	},
	fontSize = size,
	lineHeight = size * 1.1f,
	fontFamily = FontFamily.Monospace,
	letterSpacing = letterSpacing,
	color = look.drawColor,
	maxLines = 1,
	softWrap = false,
	style = clockTextStyle(shadow),
)

private fun DrawScope.ring(progress: Float, stroke: Dp) {
	val width = stroke.toPx()
	// As far from the edge as the round ends need
	val inset = width * 1.5f
	val style = Stroke(width, cap = StrokeCap.Round)
	drawCircle(EphyroColors.SurfaceHigh, radius = size.minDimension / 2 - inset, style = style)
	if (progress > 0f) drawArc(
		color = EphyroColors.Accent,
		startAngle = -90f,
		sweepAngle = progress * 360f,
		useCenter = false,
		topLeft = Offset(inset, inset),
		size = Size(size.width - 2 * inset, size.height - 2 * inset),
		style = style,
	)
}

/** The dial in units of its preview, which was 56 wide. */
private fun DrawScope.dial(time: ClockTime, seconds: Boolean, color: Color) {
	val unit = size.minDimension / 56f
	fun hand(angle: Float, from: Float, to: Float, width: Float, color: Color) = rotate(angle) {
		drawLine(
			color = color,
			start = Offset(center.x, center.y - from * unit),
			end = Offset(center.x, center.y - to * unit),
			strokeWidth = width * unit,
			cap = StrokeCap.Round,
		)
	}
	drawCircle(color, radius = 25f * unit, style = Stroke(1.5f * unit))
	repeat(QUARTERS) { hand(it * 360f / QUARTERS, from = 18f, to = 22f, width = 1.5f, color) }
	hand(time.hourAngle, from = 0f, to = 13f, width = 3f, color)
	hand(time.minuteAngle(seconds), from = 0f, to = 18f, width = 2f, EphyroColors.Accent)
	if (seconds) hand(time.secondAngle, from = 0f, to = 19f, width = 1f, SecondHand)
}

private val SecondHand = Color(0xFFED93B1)
