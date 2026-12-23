package org.jellyfin.androidtv.ui.tv.details

import android.graphics.ComposeShader
import android.graphics.PorterDuff
import android.os.Build
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.ShaderBrush
import org.jellyfin.androidtv.ui.base.EphyroColors

/** How much of the backdrop is left while the rows have the focus. */
private const val DIM_ALPHA = 170f / 255f

/**
 * Darkens the backdrop of the details page: solid on the left behind the text, fading out towards the right so the sharp
 * picture shows there, and dark again at the bottom behind the rows. [dim] (0 to 1, read while drawing) darkens all of
 * it while the rows have the focus. Everything in one pass over the screen: every full-screen layer costs the weak TV
 * graphics chip a lot.
 */
fun Modifier.detailScrim(dim: () -> Float): Modifier = drawWithCache {
	val color = EphyroColors.Background
	fun alpha(value: Float) = color.copy(alpha = value)
	val left = LinearGradientShader(
		from = Offset.Zero,
		to = Offset(size.width, 0f),
		colors = listOf(color, alpha(0.92f), alpha(0.55f), alpha(0f), alpha(0f)),
		colorStops = listOf(0f, 0.3f, 0.5f, 0.75f, 1f),
	)
	val vertical = LinearGradientShader(
		from = Offset.Zero,
		to = Offset(0f, size.height),
		colors = listOf(alpha(0.55f), alpha(0f), alpha(0f), color, color),
		colorStops = listOf(0f, 0.18f, 0.5f, 0.85f, 1f),
	)
	if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
		// The graphics chip combines two gradients in one pass only from Android 9 on
		val layers = listOf(ShaderBrush(vertical), ShaderBrush(left))
		return@drawWithCache onDrawBehind {
			layers.forEach { drawRect(it) }
			val amount = dim().coerceIn(0f, 1f) * DIM_ALPHA
			if (amount > 0f) drawRect(color, alpha = amount)
		}
	}
	val scrim = ShaderBrush(ComposeShader(left, vertical, PorterDuff.Mode.SRC_OVER))
	onDrawBehind { drawRect(scrim, colorFilter = dimFilter(color, dim())) }
}

/** The scrim has one colour, so darkening it further only raises its alpha: a' = a + dim * (1 - a). */
private fun dimFilter(color: Color, dim: Float): ColorFilter? {
	if (dim <= 0f) return null
	val amount = dim.coerceAtMost(1f) * DIM_ALPHA
	return ColorFilter.colorMatrix(
		ColorMatrix(
			floatArrayOf(
				0f, 0f, 0f, 0f, color.red * MAX,
				0f, 0f, 0f, 0f, color.green * MAX,
				0f, 0f, 0f, 0f, color.blue * MAX,
				0f, 0f, 0f, 1f - amount, amount * MAX,
			)
		)
	)
}

private const val MAX = 255f
