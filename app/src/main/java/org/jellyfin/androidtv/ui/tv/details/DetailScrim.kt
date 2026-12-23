package org.jellyfin.androidtv.ui.tv.details

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.LinearGradientShader
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.composable.modifier.drawScrim

/** How much of the backdrop is covered while the rows have the focus. */
private const val DIM_ALPHA = 170f / 255f

/**
 * Darkens the backdrop of the details page: solid on the left behind the text, fading out towards the right so the sharp
 * picture shows there, and dark again at the bottom behind the rows. [dim] (0 to 1, read while drawing) darkens all of
 * it while the rows have the focus.
 */
fun Modifier.detailScrim(dim: () -> Float): Modifier {
	val color = EphyroColors.Background
	fun alpha(value: Float) = color.copy(alpha = value)

	return drawScrim(dimColor = color, dim = { dim() * DIM_ALPHA }) { size ->
		listOf(
			LinearGradientShader(
				from = Offset.Zero,
				to = Offset(size.width, 0f),
				colors = listOf(color, alpha(0.92f), alpha(0.55f), alpha(0f), alpha(0f)),
				colorStops = listOf(0f, 0.3f, 0.5f, 0.75f, 1f),
			),
			LinearGradientShader(
				from = Offset.Zero,
				to = Offset(0f, size.height),
				colors = listOf(alpha(0.55f), alpha(0f), alpha(0f), color, color),
				colorStops = listOf(0f, 0.18f, 0.5f, 0.85f, 1f),
			),
		)
	}
}
