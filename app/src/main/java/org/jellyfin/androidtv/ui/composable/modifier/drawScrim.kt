package org.jellyfin.androidtv.ui.composable.modifier

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

private const val SCRIM_WIDTH = 240
private const val SCRIM_HEIGHT = 135

/**
 * Darkens the whole screen with the [gradients], the first one at the bottom. They are drawn once into a small picture,
 * which is stretched over the screen: gradients this soft look the same, but combining two of them for every pixel of
 * every frame alone took the weak graphics chip of a TV longer than a frame may last.
 *
 * [dim] (0 to 1, read while drawing) covers all of it with [dimColor] on top.
 */
fun Modifier.drawScrim(
	dimColor: Color = Color.Transparent,
	dim: () -> Float = { 0f },
	gradients: (Size) -> List<Shader>,
): Modifier = drawWithCache {
	if (size.isEmpty()) return@drawWithCache onDrawBehind { }

	val picture = Bitmap.createBitmap(SCRIM_WIDTH, SCRIM_HEIGHT, Bitmap.Config.ARGB_8888)
	Canvas(picture).apply {
		scale(SCRIM_WIDTH / size.width, SCRIM_HEIGHT / size.height)
		for (gradient in gradients(size)) drawRect(0f, 0f, size.width, size.height, Paint().apply { shader = gradient })
	}
	val image = picture.asImageBitmap()
	val screen = IntSize(size.width.roundToInt(), size.height.roundToInt())

	onDrawBehind {
		drawImage(image, dstSize = screen)
		val amount = dim().coerceIn(0f, 1f)
		if (amount > 0f) drawRect(dimColor, alpha = amount)
	}
}
