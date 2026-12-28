package org.jellyfin.playback.media3.exoplayer

import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi

/** Two lines of text, as part of the height. How high a text gets is only known once it is drawn. */
private const val TEXT_HEIGHT = 0.12f
private const val LOWER_HALF = 0.5f

/**
 * These cues moved up so far that they end at [free], a part of the height from the top. All in the lower half move together, those
 * above stay. Text without a place of its own is moved by the padding of the view.
 */
@OptIn(UnstableApi::class)
internal fun List<Cue>.above(free: Float): List<Cue> {
	if (free >= 1f) return this
	val shift = (filter { it.isLow }.maxOfOrNull { it.bottom } ?: return this) - free
	if (shift <= 0f) return this
	return map { cue ->
		if (!cue.isLow) cue
		else cue.buildUpon().setLine((cue.place - shift).coerceAtLeast(0f), Cue.LINE_TYPE_FRACTION).setLineAnchor(cue.anchor).build()
	}
}

private val Cue.isPlaced get() = line != Cue.DIMEN_UNSET && (lineType == Cue.LINE_TYPE_FRACTION || line < 0)
private val Cue.isLow get() = isPlaced && place >= LOWER_HALF

/** A line counted from the bottom (-1 is the last one) stands at the lower edge here. */
private val Cue.place get() = if (lineType == Cue.LINE_TYPE_FRACTION) line else 1f + (line + 1) * TEXT_HEIGHT / 2
private val Cue.anchor get() = if (lineType == Cue.LINE_TYPE_FRACTION) lineAnchor else Cue.ANCHOR_TYPE_END
private val Cue.height get() = if (bitmap != null && bitmapHeight != Cue.DIMEN_UNSET) bitmapHeight else TEXT_HEIGHT
private val Cue.bottom
	get() = when (anchor) {
		Cue.ANCHOR_TYPE_END -> place
		Cue.ANCHOR_TYPE_MIDDLE -> place + height / 2
		else -> place + height
	}
