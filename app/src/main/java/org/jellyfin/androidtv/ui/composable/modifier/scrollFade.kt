package org.jellyfin.androidtv.ui.composable.modifier

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection

/**
 * Lets the content of a horizontally scrolled row fade out over [width] at each side where it goes on, instead of
 * cutting it off. A side whose end is reached does not fade; close to the end the fade gets narrower, so it never jumps.
 * Goes before horizontalScroll([state]). Use a [FadeBringIntoViewSpec] with it, so the focused item is not in the fade.
 */
fun Modifier.horizontalScrollFade(state: ScrollState, width: Dp) = this
	.graphicsLayer {
		// Only a row that scrolls needs a layer of its own
		compositingStrategy = if (state.maxValue in 1 until Int.MAX_VALUE) CompositingStrategy.Offscreen else CompositingStrategy.Auto
	}
	.drawWithContent {
		drawContent()
		val (start, end) = scrollFadeWidths(state.value, state.maxValue, width.toPx())
		val rtl = layoutDirection == LayoutDirection.Rtl
		val left = if (rtl) end else start
		val right = if (rtl) start else end
		if (left > 0f) drawRect(
			brush = Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black, startX = 0f, endX = left),
			size = Size(left, size.height),
			blendMode = BlendMode.DstIn,
		)
		if (right > 0f) drawRect(
			brush = Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent, startX = size.width - right, endX = size.width),
			topLeft = Offset(size.width - right, 0f),
			size = Size(right, size.height),
			blendMode = BlendMode.DstIn,
		)
	}

/** The fade is this much wider than what is left to scroll, so a few cut letters still fade softly. */
private const val FADE_PER_REST = 4f

/** The width of the fade at the start and the end of a row scrolled to [value] of [maxValue] (unknown before layout). */
internal fun scrollFadeWidths(value: Int, maxValue: Int, width: Float): Pair<Float, Float> {
	if (maxValue <= 0 || maxValue == Int.MAX_VALUE) return 0f to 0f
	fun fade(rest: Int) = (rest * FADE_PER_REST).coerceIn(0f, width)
	return fade(value) to fade(maxValue - value)
}

/** Scrolls the focused item just far enough that it keeps [fade] pixels to both sides, where [horizontalScrollFade] fades. */
@OptIn(ExperimentalFoundationApi::class)
class FadeBringIntoViewSpec(private val fade: Float) : BringIntoViewSpec {
	override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
		// An item too wide for the space between the fades is centred
		if (size + 2 * fade > containerSize) return offset + (size - containerSize) / 2
		return when {
			offset < fade -> offset - fade
			offset + size > containerSize - fade -> offset + size - (containerSize - fade)
			else -> 0f
		}
	}
}
