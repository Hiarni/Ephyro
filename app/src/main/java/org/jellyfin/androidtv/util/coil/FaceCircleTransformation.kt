package org.jellyfin.androidtv.util.coil

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import androidx.core.graphics.applyCanvas
import androidx.core.graphics.createBitmap
import coil3.size.Size
import coil3.transform.Transformation
import kotlin.math.min

/**
 * Cuts a circle out of the picture of a person. A portrait is cut above its middle, where the face is; Coil's own
 * circle takes the middle and cuts into the forehead.
 */
class FaceCircleTransformation : Transformation() {
	override val cacheKey: String = "face-circle"

	override suspend fun transform(input: Bitmap, size: Size): Bitmap {
		val side = min(input.width, input.height)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
			shader = BitmapShader(input, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
				setLocalMatrix(Matrix().apply { setTranslate(-(input.width - side) / 2f, -faceTop(input.height, side).toFloat()) })
			}
		}
		return createBitmap(side, side).applyCanvas { drawCircle(side / 2f, side / 2f, side / 2f, paint) }
	}
}

/** Where a square of [side] starts in a picture of a person that is [height] high: a fifth of the rest is above it. */
internal fun faceTop(height: Int, side: Int): Int = (height - side).coerceAtLeast(0) / 5
