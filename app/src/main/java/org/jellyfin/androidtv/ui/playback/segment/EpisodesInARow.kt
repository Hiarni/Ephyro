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

	/** [seen]: when it was asked for last, at first the same as [at]. */
	private class Started(val id: UUID, val series: UUID, val at: Duration, val length: Duration, val inARow: Boolean, var seen: Duration = at)

	private var last: Started? = null

	/** [item] starts to play; returns whether it is at least the second episode in a row. Asked again the same evening the answer stays. */
	fun started(item: BaseItemDto?): Boolean {
		val series = item?.seriesId?.takeIf { item.type == BaseItemKind.EPISODE }
		// Trailers and intros of the cinema mode play in between
		if (item == null || series == null) return false

		val time = now()
		val before = last?.takeIf { it.series == series }
		val sameEvening = before != null && time - before.seen <= before.length + BREAK
		if (before?.id == item.id && sameEvening) {
			before.seen = time
			return before.inARow
		}

		val inARow = when {
			before == null || !sameEvening -> false
			time - before.at < BROWSED -> before.inARow
			else -> true
		}
		last = Started(item.id, series, time, item.runTimeTicks?.ticks ?: Duration.ZERO, inARow)
		return inARow
	}
}
