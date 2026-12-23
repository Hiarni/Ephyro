package org.jellyfin.androidtv.ui.tv.header

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.unit.TextUnit
import org.jellyfin.androidtv.ui.base.LocalTextStyle

/**
 * TextView measured a line from the font's top to its bottom (includeFontPadding), Compose only from ascent to descent:
 * with the font padding titles, chips and counter are as high as the old ones and everything below stays in place.
 */
private val FontPadding = PlatformTextStyle(includeFontPadding = true)

@Composable
@ReadOnlyComposable
internal fun paddedTextStyle() = LocalTextStyle.current.copy(platformStyle = FontPadding)

/** Measures the content at most so wide that it ends [gap] before the header bar, whose width [headerWidth] gives. */
internal fun Modifier.endBeforeHeader(headerWidth: () -> Int, gap: TextUnit) = layout { measurable, constraints ->
	val end = headerWidth() + gap.roundToPx()
	val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = (constraints.maxWidth - end).coerceAtLeast(0)))
	layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}
