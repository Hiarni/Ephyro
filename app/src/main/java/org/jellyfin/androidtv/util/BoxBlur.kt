package org.jellyfin.androidtv.util

import android.graphics.Bitmap

/**
 * Blurs a small bitmap once on the CPU. A blur drawn by the GPU on every frame is expensive on weak TV devices, a
 * backdrop that is already blurred costs nothing extra while the screen redraws.
 */
fun Bitmap.boxBlurred(radius: Int, passes: Int = 3): Bitmap {
	val pixels = IntArray(width * height)
	getPixels(pixels, 0, width, 0, 0, width, height)
	boxBlurPixels(pixels, width, height, radius, passes)
	return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}

/**
 * Blurs ARGB [pixels] in place. Several box blur passes come close to a gaussian blur. Edges repeat the outermost
 * pixel, so the borders do not fade to black.
 */
fun boxBlurPixels(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int = 3) {
	if (radius <= 0 || width <= 0 || height <= 0) return
	val temp = IntArray(pixels.size)
	repeat(passes) {
		blurLines(pixels, temp, lines = height, length = width, step = 1, lineStep = width, radius = radius)
		blurLines(temp, pixels, lines = width, length = height, step = width, lineStep = 1, radius = radius)
	}
}

@Suppress("LongParameterList")
private fun blurLines(src: IntArray, dst: IntArray, lines: Int, length: Int, step: Int, lineStep: Int, radius: Int) {
	val window = radius * 2 + 1
	for (line in 0 until lines) {
		val start = line * lineStep
		var a = 0
		var r = 0
		var g = 0
		var b = 0
		for (i in -radius..radius) {
			val p = src[start + i.coerceIn(0, length - 1) * step]
			a += p ushr 24
			r += p shr 16 and 0xFF
			g += p shr 8 and 0xFF
			b += p and 0xFF
		}
		for (i in 0 until length) {
			dst[start + i * step] = (a / window shl 24) or (r / window shl 16) or (g / window shl 8) or (b / window)
			val out = src[start + (i - radius).coerceIn(0, length - 1) * step]
			val add = src[start + (i + radius + 1).coerceIn(0, length - 1) * step]
			a += (add ushr 24) - (out ushr 24)
			r += (add shr 16 and 0xFF) - (out shr 16 and 0xFF)
			g += (add shr 8 and 0xFF) - (out shr 8 and 0xFF)
			b += (add and 0xFF) - (out and 0xFF)
		}
	}
}
