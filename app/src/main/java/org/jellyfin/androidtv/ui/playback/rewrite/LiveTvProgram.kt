package org.jellyfin.androidtv.ui.playback.rewrite

import org.jellyfin.sdk.model.api.BaseItemDto
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toKotlinDuration

/**
 * The playing live channel as the server last described it, with its current program if it has one.
 */
data class LiveTvProgram(
	val channel: BaseItemDto,
	val program: BaseItemDto?,
	val start: Instant?,
	val end: Instant?,
)

/**
 * The SDK turns the times of the server into the local time of [zone].
 */
fun BaseItemDto.toLiveTvProgram(zone: ZoneId): LiveTvProgram {
	fun LocalDateTime.toInstantHere() = atZone(zone).toInstant()

	return LiveTvProgram(
		channel = this,
		program = currentProgram,
		start = currentProgram?.startDate?.toInstantHere(),
		end = currentProgram?.endDate?.toInstantHere(),
	)
}

/**
 * Progress within the current program: [live] is how far the broadcast is, [playback] what the viewer sees, both from the start of
 * the program. They differ once playback was paused. [duration] is null when the end is not known.
 */
data class LiveTvProgress(
	val live: Duration,
	val playback: Duration,
	val duration: Duration?,
) {
	val behindLive: Duration get() = live - playback
	val liveFraction: Float get() = live.fraction()
	val playbackFraction: Float get() = playback.fraction()

	private fun Duration.fraction(): Float = when {
		duration == null || duration <= Duration.ZERO -> 0f
		else -> (this / duration).toFloat().coerceIn(0f, 1f)
	}
}

/**
 * Progress of [program] at [now], or null without a known start.
 *
 * A stream made by the server starts when it is opened: [streamStart] is the moment its position 0 was broadcast and [position] how
 * far it was played, together the time of day on screen. A channel played directly ([streamStart] null) counts as live, as before.
 *
 * The legacy player meant the same (getRealTimeProgress, getTimeShiftedProgress) but read the local start of the program as UTC and
 * added the real time a second time, so its shifted value was off by both.
 */
fun liveTvProgress(program: LiveTvProgram, now: Instant, position: Duration, streamStart: Instant?): LiveTvProgress? {
	val start = program.start ?: return null
	val live = start.until(now).coerceAtLeast(Duration.ZERO)
	val playback = if (streamStart == null) live else (start.until(streamStart) + position).coerceIn(Duration.ZERO, live)

	return LiveTvProgress(live = live, playback = playback, duration = program.end?.let { start.until(it) })
}

private val PROGRAM_CHECK_MIN = 1.minutes
private val PROGRAM_CHECK_UNKNOWN = 5.minutes
private val PROGRAM_END_MARGIN = 5.seconds

/**
 * How long to wait before asking the server for the program again: until shortly after the current one ended, so its successor shows
 * up by itself. [program] is null when the last request failed.
 */
fun nextProgramCheck(program: LiveTvProgram?, now: Instant): Duration = when {
	program == null -> PROGRAM_CHECK_MIN
	program.end == null -> PROGRAM_CHECK_UNKNOWN
	else -> (now.until(program.end) + PROGRAM_END_MARGIN).coerceAtLeast(PROGRAM_CHECK_MIN)
}

private fun Instant.until(other: Instant): Duration = java.time.Duration.between(this, other).toKotlinDuration()
