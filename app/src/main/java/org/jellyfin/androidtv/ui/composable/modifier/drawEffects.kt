package org.jellyfin.androidtv.ui.composable.modifier

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale

// A page that comes back from the back stack keeps its views (they were only taken off the window). After that Compose no
// longer calls a graphicsLayer block when the state it reads changes, until its node is placed anew; drawing goes on.
// What fades or zooms on such a page without being placed again therefore does it while drawing.

/** Fades the content, [alpha] (0 to 1) is read while drawing. For small content: it is drawn into a buffer meanwhile. */
fun Modifier.drawFade(alpha: () -> Float): Modifier = drawWithContent {
	val value = alpha()
	when {
		value <= 0f -> Unit
		value >= 1f -> drawContent()
		else -> drawIntoCanvas { canvas ->
			canvas.saveLayer(Rect(0f, 0f, size.width, size.height), Paint().apply { this.alpha = value })
			drawContent()
			canvas.restore()
		}
	}
}

/** Zooms the content around its centre by [factor], read while drawing. */
fun Modifier.drawZoom(factor: () -> Float): Modifier = drawWithContent {
	val value = factor()
	if (value == 1f) drawContent() else scale(value) { this@drawWithContent.drawContent() }
}
