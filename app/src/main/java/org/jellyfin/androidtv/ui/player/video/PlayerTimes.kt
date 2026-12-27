package org.jellyfin.androidtv.ui.player.video

import java.time.LocalDateTime
import kotlin.time.Duration
import kotlin.time.toJavaDuration

/** "1:12:04", without hours "2:04". */
fun formatPosition(position: Duration): String = position.coerceAtLeast(Duration.ZERO).toComponents { hours, minutes, seconds, _ ->
	if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
}

/** "−1:10:53", with the minus sign of the digits' width. */
fun formatRemaining(position: Duration, duration: Duration): String = "\u2212" + formatPosition(duration - position)

/** How far a jump goes, "+1:30" or "−0:10". */
fun formatOffset(offset: Duration): String = (if (offset.isNegative()) "\u2212" else "+") + formatPosition(offset.absoluteValue)

/** When a video at [position] is over if it plays on from [now] with [speed]. */
fun endTime(now: LocalDateTime, position: Duration, duration: Duration, speed: Float): LocalDateTime {
	val left = (duration - position).coerceAtLeast(Duration.ZERO) / speed.coerceAtLeast(MIN_SPEED).toDouble()
	return now.plus(left.toJavaDuration())
}

private const val MIN_SPEED = 0.1f

/** The chapter at [position], -1 before the first of [starts]. */
fun chapterAt(starts: List<Duration>, position: Duration): Int = starts.indexOfLast { it <= position }

/** Where the preview picture of a position is: the sheet [sheet] and the upper left corner in it. */
data class TrickplayTile(val sheet: Int, val x: Int, val y: Int)

/** Finds the tile of [position] in sheets of [columns] x [rows] tiles of [width] x [height] px, one every [interval] ms. */
@Suppress("LongParameterList")
fun trickplayTile(position: Duration, interval: Int, columns: Int, rows: Int, width: Int, height: Int, count: Int): TrickplayTile? {
	if (interval <= 0 || columns <= 0 || rows <= 0) return null
	// The server may have stopped a tile early
	val last = (count - 1).coerceAtLeast(0)
	val tile = (position.inWholeMilliseconds / interval).toInt().coerceIn(0, if (count > 0) last else Int.MAX_VALUE)
	val inSheet = tile % (columns * rows)
	return TrickplayTile(sheet = tile / (columns * rows), x = inSheet % columns * width, y = inSheet / columns * height)
}

/** Decoded pixels kept of a sheet: 100 pictures of 320 x 180 px need 23 MB, 100 of 720 x 404 px would need 116 MB. */
private const val STRIP_BYTES = 32 * 1024 * 1024
private const val BYTES_PER_PIXEL = 4

/** The largest power of two that a picture of [width] x [height] px can be made smaller by and still fills [minWidth] x [minHeight] px. */
fun trickplaySample(width: Int, height: Int, minWidth: Int, minHeight: Int): Int {
	var sample = 1
	while (width / (sample * 2) >= minWidth.coerceAtLeast(1) && height / (sample * 2) >= minHeight.coerceAtLeast(1)) sample *= 2
	return sample
}

/**
 * The rows of pictures to decode together for the one in [row]: as many as fit into [maxBytes] on a sheet of [sheetWidth] px with
 * [rows] rows of [height] px, made smaller by [sample]. Always at least that row.
 */
@Suppress("LongParameterList")
fun trickplayStrip(row: Int, rows: Int, sheetWidth: Int, height: Int, sample: Int, maxBytes: Int = STRIP_BYTES): IntRange {
	val rowBytes = (sheetWidth / sample).toLong() * (height / sample) * BYTES_PER_PIXEL
	val count = (maxBytes / rowBytes.coerceAtLeast(1)).coerceIn(1, rows.coerceAtLeast(1).toLong()).toInt()
	val first = row / count * count
	return first..minOf(first + count - 1, rows - 1).coerceAtLeast(row)
}

/** Of the picture [widths] the server has, the smallest that fills [minWidth] px, otherwise the largest. */
fun trickplayWidth(widths: Collection<Int>, minWidth: Int): Int? =
	widths.filter { it >= minWidth }.minOrNull() ?: widths.maxOrNull()
