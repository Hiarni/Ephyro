package org.jellyfin.androidtv.util.coil

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import coil3.size.Size
import coil3.transform.Transformation
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The square in the middle of an image, [side] pixels wide, where every pixel is the average of all it covers.
 *
 * Android shrinks a PNG while decoding by leaving out whole rows and columns, and scaling a large bitmap in one step only
 * looks at the nearest four pixels. Both turn the fine lines of a picture shown very small into jagged edges.
 */
class SmoothSquareTransformation(private val side: Int) : Transformation() {
	override val cacheKey: String = "smooth-square-$side"

	override suspend fun transform(input: Bitmap, size: Size): Bitmap {
		val length = min(input.width, input.height)
		if (side <= 0 || length <= side) return input
		val pixels = IntArray(length * length)
		input.getPixels(pixels, 0, length, (input.width - length) / 2, (input.height - length) / 2, length, length)
		return createBitmap(side, side).apply {
			setPixels(averageSquare(pixels, length, side), 0, side, 0, 0, side, side)
		}
	}
}

/** Shrinks a square of [from] × [from] ARGB pixels to [to] × [to]; pixels on a border count with the part that lies inside. */
internal fun averageSquare(pixels: IntArray, from: Int, to: Int): IntArray {
	val step = from / to.toFloat()
	return IntArray(to * to) { index ->
		val left = index % to * step
		val top = index / to * step
		averageArea(pixels, from, left, top, left + step, top + step)
	}
}

private fun averageArea(pixels: IntArray, width: Int, left: Float, top: Float, right: Float, bottom: Float): Int {
	var alpha = 0f
	var red = 0f
	var green = 0f
	var blue = 0f
	var area = 0f
	for (y in top.toInt() until min(ceil(bottom).toInt(), width)) {
		val rowWeight = min(bottom, y + 1f) - maxOf(top, y.toFloat())
		for (x in left.toInt() until min(ceil(right).toInt(), width)) {
			val weight = rowWeight * (min(right, x + 1f) - maxOf(left, x.toFloat()))
			val pixel = pixels[y * width + x]
			// Colours count as much as they are visible, or see-through pixels would darken the edges
			val visible = weight * (pixel ushr 24)
			alpha += visible
			red += visible * (pixel shr 16 and 0xFF)
			green += visible * (pixel shr 8 and 0xFF)
			blue += visible * (pixel and 0xFF)
			area += weight
		}
	}
	if (alpha <= 0f || area <= 0f) return 0
	fun channel(value: Float) = value.roundToInt().coerceIn(0, 0xFF)
	return (channel(alpha / area) shl 24) or (channel(red / alpha) shl 16) or (channel(green / alpha) shl 8) or channel(blue / alpha)
}
