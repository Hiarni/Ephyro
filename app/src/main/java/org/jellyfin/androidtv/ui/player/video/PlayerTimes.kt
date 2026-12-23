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
