package org.jellyfin.androidtv.ui.playback.segment

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.extensions.ticks
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

/**
 * Knows whether an episode follows one of the same series that was just watched, for
 * [MediaSegmentAction.SKIP_IN_A_ROW]. [now] is a clock that only goes forward.
 */
class EpisodesInARow(private val now: () -> Duration) {
	companion object {
		/** Longer after the end of the last episode a new evening begins. */
		private val BREAK = 1.hours

		/** An episode left sooner was the wrong one: it does not count, nor does it end a row. */
		private val BROWSED = 2.minutes
	}

	private class Started(val id: UUID, val series: UUID, val at: Duration, val length: Duration, val inARow: Boolean)

	private var last: Started? = null

	/** [item] starts to play; returns whether it is at least the second episode in a row. Asked again the answer stays. */
	fun started(item: BaseItemDto?): Boolean {
		val series = item?.seriesId?.takeIf { item.type == BaseItemKind.EPISODE }
		// Trailers and intros of the cinema mode play in between
		if (item == null || series == null) return false

		val time = now()
		val before = last?.takeIf { it.series == series }
		if (before?.id == item.id) return before.inARow

		val elapsed = before?.let { time - it.at }
		val inARow = when {
			before == null || elapsed == null || elapsed > before.length + BREAK -> false
			elapsed < BROWSED -> before.inARow
			else -> true
		}
		last = Started(item.id, series, time, item.runTimeTicks?.ticks ?: Duration.ZERO, inARow)
		return inARow
	}
}
