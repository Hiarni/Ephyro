package org.jellyfin.androidtv.ui.base.focus

import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import org.jellyfin.androidtv.preference.constant.FocusFrameStyle
import kotlin.math.roundToInt

/**
 * The bands of one frame look for one cover size, worked out once: offsets, alphas and strokes. Drawing them only
 * issues the strokes, nothing is allocated per frame.
 */
class FocusFramePainter internal constructor(
	val look: FocusFrameLook,
	val width: Float,
	val height: Float,
	val radius: Float,
	val density: Float,
) {
	private val rects: Array<FocusFrameBandRect>
	private val alphas: FloatArray
	private val strokes: Array<Stroke>
	private val argb = look.color.toArgb()

	init {
		val bands = focusFrameBands(look.style, density, width, height)
		rects = Array(bands.size) { focusFrameBandRect(bands[it], width, height, radius) }
		alphas = FloatArray(bands.size) { bands[it].alpha }
		strokes = Array(bands.size) { Stroke(bands[it].width) }
	}

	fun matches(look: FocusFrameLook, width: Float, height: Float, radius: Float, density: Float) =
		this.look == look && this.width == width && this.height == height && this.radius == radius && this.density == density

	/** Draws the frame around a cover at the scope's origin; the glow reaches beyond it, nothing clips it here. */
	fun draw(scope: DrawScope) {
		val color = look.color
		for (i in rects.indices) {
			val rect = rects[i]
			scope.drawRoundRect(
				color = color,
				topLeft = Offset(rect.left, rect.top),
				size = Size(rect.width, rect.height),
				cornerRadius = CornerRadius(rect.radius),
				style = strokes[i],
				alpha = alphas[i],
			)
		}
	}

	/**
	 * The same frame on the canvas of a classic view, around a cover whose top left corner is at [left], [top]. [paint]
	 * is the view's stroke paint, set anew for every band, so nothing is allocated.
	 */
	fun draw(canvas: Canvas, paint: Paint, left: Float, top: Float) {
		val colorAlpha = argb ushr 24
		for (i in rects.indices) {
			val rect = rects[i]
			paint.color = argb
			paint.alpha = (colorAlpha * alphas[i]).roundToInt().coerceIn(0, 255)
			paint.strokeWidth = strokes[i].width
			val x = left + rect.left
			val y = top + rect.top
			canvas.drawRoundRect(x, y, x + rect.width, y + rect.height, rect.radius, rect.radius, paint)
		}
	}
}

/**
 * The last few painters, shared by all cards: the cards of a grid or row have the same size, so a focus move finds the
 * painter of the card before. Looked up without allocating; main thread only.
 */
internal object FocusFramePainters {
	private const val SIZE = 8
	private val painters = ArrayList<FocusFramePainter>(SIZE)

	fun get(look: FocusFrameLook, width: Float, height: Float, radius: Float, density: Float): FocusFramePainter {
		for (i in painters.indices) {
			val painter = painters[i]
			if (painter.matches(look, width, height, radius, density)) return painter
		}
		val painter = FocusFramePainter(look, width, height, radius, density)
		if (painters.size >= SIZE) painters.removeAt(painters.lastIndex)
		painters.add(0, painter)
		return painter
	}
}

/**
 * Draws the focus frame of [look] around a cover of [coverSize] with [radius] px corners at the origin. Covers are drawn
 * in whole pixels, so pass the size they are drawn in: the frame then sits on the cover's edge without a gap.
 */
fun DrawScope.drawFocusFrame(look: FocusFrameLook, coverSize: Size, radius: Float) {
	if (look.style == FocusFrameStyle.OFF || coverSize.width <= 0f || coverSize.height <= 0f) return
	FocusFramePainters.get(look, coverSize.width, coverSize.height, radius, density).draw(this)
}

/**
 * The focus frame of [look] on the canvas of a classic view, around a cover of [width] x [height] px with [radius] px
 * corners whose top left corner is at [left], [top]: the same bands as [drawFocusFrame] of the Compose cards. [paint]
 * belongs to the view (anti-aliased stroke); the glow reaches beyond the cover, so the parents must not clip it.
 */
@Suppress("LongParameterList")
fun Canvas.drawFocusFrame(
	look: FocusFrameLook,
	paint: Paint,
	left: Float,
	top: Float,
	width: Float,
	height: Float,
	radius: Float,
	density: Float,
) {
	if (look.style == FocusFrameStyle.OFF || width <= 0f || height <= 0f) return
	FocusFramePainters.get(look, width, height, radius, density).draw(this, paint, left, top)
}

/**
 * The focus frame of the shared settings ([look]) around this element in the form of [shape], drawn above its content
 * and, with a glow, beyond its bounds. [focused] is read while drawing (a state read there redraws only this element);
 * without it the frame is always drawn, for a modifier that is only added while focused, so unfocused cards have no
 * frame node at all.
 */
fun Modifier.focusFrame(
	shape: CornerBasedShape,
	look: State<FocusFrameLook>,
	focused: (() -> Boolean)? = null,
): Modifier = this then FocusFrameElement(shape, look, focused)

private data class FocusFrameElement(
	val shape: CornerBasedShape,
	val look: State<FocusFrameLook>,
	val focused: (() -> Boolean)?,
) : ModifierNodeElement<FocusFrameNode>() {
	override fun create() = FocusFrameNode(shape, look, focused)

	override fun update(node: FocusFrameNode) {
		node.shape = shape
		node.look = look
		node.focused = focused
		node.invalidateDraw()
	}

	override fun InspectorInfo.inspectableProperties() {
		name = "focusFrame"
	}
}

private class FocusFrameNode(
	var shape: CornerBasedShape,
	var look: State<FocusFrameLook>,
	var focused: (() -> Boolean)?,
) : Modifier.Node(), DrawModifierNode {
	override val shouldAutoInvalidate = false

	override fun ContentDrawScope.draw() {
		drawContent()
		if (focused?.invoke() == false) return
		drawFocusFrame(look.value, size, shape.topStart.toPx(size, this))
	}
}
