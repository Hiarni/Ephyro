package org.jellyfin.androidtv.ui.tv.guide

import androidx.compose.runtime.Immutable
import org.jellyfin.androidtv.preference.LiveTvPreferences
import org.jellyfin.androidtv.ui.livetv.ChannelSorting
import org.jellyfin.androidtv.ui.livetv.GuideFilters
import org.jellyfin.androidtv.util.sdk.isNew
import org.jellyfin.sdk.model.api.BaseItemDto
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId

private const val MINUTES_PER_HOUR = 60
private const val HALF_HOUR = 30

/** Hours in the guide, and with a filter: that one asks for all channels at once. */
private const val HOURS = 9
private const val FILTERED_HOURS = 4

/** A mark at the start needs this much room before the next one. */
private const val MIN_MARK_DISTANCE = 8

/** The time the guide shows. Everything in it is told in minutes since [start], a whole minute. */
@Immutable
data class GuideWindow(val start: LocalDateTime, val hours: Int, private val zone: ZoneId = ZoneId.systemDefault()) {
	val minutes get() = hours * MINUTES_PER_HOUR
	val end: LocalDateTime get() = timeAt(minutes)

	fun timeAt(minute: Int): LocalDateTime = start.atZone(zone).plusMinutes(minute.toLong()).toLocalDateTime()

	/**
	 * The minute of [time], at the edge when it lies outside. The hour that comes twice when the clocks go back is the
	 * second one if the first lies before the minute [from].
	 */
	fun minuteOf(time: LocalDateTime, from: Int = 0): Int {
		val begin = start.atZone(zone)
		val first = time.atZone(zone)
		val minute = Duration.between(begin, first).toMinutes()
		return (if (minute < from) Duration.between(begin, first.withLaterOffsetAtOverlap()).toMinutes() else minute)
			.coerceIn(0L, minutes.toLong()).toInt()
	}

	/** The minutes the timeline names: the start and every half hour. */
	fun marks(): List<Int> {
		val first = (HALF_HOUR - start.minute % HALF_HOUR) % HALF_HOUR
		return buildList {
			if (first >= MIN_MARK_DISTANCE) add(0)
			addAll(first until minutes step HALF_HOUR)
		}
	}
}

enum class GuideBadge { NEW, PREMIERE, REPEAT, LIVE, RATING, HD }

/** Which timers a program has. */
enum class GuideRecording { PROGRAM, SERIES, BOTH }

enum class GuideCategory { MOVIE, NEWS, SPORTS, KIDS }

/** How the user wants the guide. */
data class GuideOptions(
	val sorting: ChannelSorting,
	val colors: Boolean,
	val badges: Set<GuideBadge>,
	val filters: GuideFilters,
) {
	val hours get() = if (filters.any()) FILTERED_HOURS else HOURS

	constructor(preferences: LiveTvPreferences, filters: GuideFilters) : this(
		sorting = ChannelSorting(preferences),
		colors = preferences[LiveTvPreferences.colorCodeGuide],
		badges = buildSet {
			add(GuideBadge.RATING)
			if (preferences[LiveTvPreferences.showNewIndicator]) add(GuideBadge.NEW)
			if (preferences[LiveTvPreferences.showPremiereIndicator]) add(GuideBadge.PREMIERE)
			if (preferences[LiveTvPreferences.showRepeatIndicator]) add(GuideBadge.REPEAT)
			if (preferences[LiveTvPreferences.showLiveIndicator]) add(GuideBadge.LIVE)
			if (preferences[LiveTvPreferences.showHDIndicator]) add(GuideBadge.HD)
		},
		filters = filters,
	)
}

/** One field of the guide: a program, or without one a time nothing is known about. */
@Immutable
data class GuideCell(
	val program: BaseItemDto?,
	val start: Int,
	val end: Int,
	/** Began before the time the guide shows. */
	val startsEarlier: Boolean = false,
	val badges: List<GuideBadge> = emptyList(),
	val category: GuideCategory? = null,
) {
	val recording: GuideRecording?
		get() = when {
			program?.seriesTimerId != null -> if (program.timerId != null) GuideRecording.BOTH else GuideRecording.SERIES
			program?.timerId != null -> GuideRecording.PROGRAM
			else -> null
		}
}

/** A channel with its programs from the start of the window to its end without a gap; null while they load. */
@Immutable
data class GuideRow(val channel: BaseItemDto, val cells: List<GuideCell>?) {
	/** The cell that runs at [minute]; the last one at the end of the window. */
	fun indexAt(minute: Int): Int {
		val cells = cells ?: return -1
		val index = cells.indexOfFirst { it.end > minute }
		return if (index == -1) cells.lastIndex else index
	}
}

/** The fields of a channel for its [programs], sorted by start; one that begins before the last one ended is left out. */
fun guideCells(programs: List<BaseItemDto>, window: GuideWindow, options: GuideOptions): List<GuideCell> {
	if (programs.isEmpty()) {
		return (0 until window.minutes step HALF_HOUR).map { GuideCell(null, it, minOf(it + HALF_HOUR, window.minutes)) }
	}
	return buildList {
		var filled = 0
		for (program in programs) {
			val start = program.startDate?.let { window.minuteOf(it, filled) } ?: 0
			val end = program.endDate?.let { window.minuteOf(it, start + 1) } ?: window.minutes
			if (start < filled || end <= start) continue
			if (start > filled) add(GuideCell(null, filled, start))
			add(
				GuideCell(
					program = program,
					start = start,
					end = end,
					startsEarlier = program.startDate?.plusMinutes(1)?.isBefore(window.start) == true,
					badges = badges(program, options.badges),
					category = if (options.colors) category(program) else null,
				)
			)
			filled = end
		}
		if (filled < window.minutes) add(GuideCell(null, filled, window.minutes))
	}
}

private fun badges(program: BaseItemDto, shown: Set<GuideBadge>) = buildList {
	val premiere = program.isPremiere == true && GuideBadge.PREMIERE in shown
	if (premiere) add(GuideBadge.PREMIERE)
	else if (program.isNew() && GuideBadge.NEW in shown) add(GuideBadge.NEW)
	if (program.isLive == true && GuideBadge.LIVE in shown) add(GuideBadge.LIVE)
	if (program.isRepeat == true && GuideBadge.REPEAT in shown) add(GuideBadge.REPEAT)
	if (!program.officialRating.isNullOrBlank() && program.officialRating != "0" && GuideBadge.RATING in shown) add(GuideBadge.RATING)
	if (program.isHd == true && GuideBadge.HD in shown) add(GuideBadge.HD)
}

private fun category(program: BaseItemDto) = when {
	program.isMovie == true -> GuideCategory.MOVIE
	program.isNews == true -> GuideCategory.NEWS
	program.isSports == true -> GuideCategory.SPORTS
	program.isKids == true -> GuideCategory.KIDS
	else -> null
}

/** What the window of a program offers, in this order. */
enum class ProgramAction { TUNE, RECORD, CANCEL_RECORDING, RECORD_SERIES, CANCEL_SERIES, SERIES_SETTINGS, FAVORITE }

fun programActions(program: BaseItemDto?, start: LocalDateTime, end: LocalDateTime, now: LocalDateTime, canRecord: Boolean): List<ProgramAction> {
	if (!end.isAfter(now)) return listOf(ProgramAction.TUNE)
	val running = !start.isAfter(now)
	return buildList {
		if (running) add(ProgramAction.TUNE)
		if (canRecord && program != null) {
			add(if (program.timerId != null) ProgramAction.CANCEL_RECORDING else ProgramAction.RECORD)
			if (program.isSeries == true && program.seriesTimerId == null) add(ProgramAction.RECORD_SERIES)
			// A series timer can also exist for what the guide does not call a series
			if (program.seriesTimerId != null) {
				add(ProgramAction.CANCEL_SERIES)
				add(ProgramAction.SERIES_SETTINGS)
			}
		}
		if (!running) add(ProgramAction.TUNE)
		add(ProgramAction.FAVORITE)
	}
}
