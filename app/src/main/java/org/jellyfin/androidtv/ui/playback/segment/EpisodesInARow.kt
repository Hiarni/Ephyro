package org.jellyfin.androidtv.ui.playback.segment

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.plus
import org.jellyfin.androidtv.ui.playback.rewrite.eventStream
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.plugin.PlayerService
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.jellyfin.queue.baseItem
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

	/** [seen]: when it was asked for last. [since]: when it went on playing, null while it does not. [played]: how long it did before. */
	private class Started(val id: UUID, val series: UUID, val length: Duration, val inARow: Boolean, var seen: Duration) {
		var since: Duration? = seen
		var played = Duration.ZERO
	}

	private var last: Started? = null

	/** The player plays [id] (again). */
	@Synchronized
	fun playing(id: UUID) {
		last?.takeIf { it.id == id && it.since == null }?.since = now()
	}

	/** The player paused or left [id], or whatever it had without one: the time until it goes on, or in the menus after it, is none it was watched. */
	@Synchronized
	fun stopped(id: UUID? = null) {
		val item = last?.takeIf { id == null || it.id == id } ?: return
		item.played += now() - (item.since ?: return)
		item.since = null
	}

	/** [item] starts to play; returns whether it is at least the second episode in a row. Asked again the same evening the answer stays. */
	@Synchronized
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
			before.played + (before.since?.let { time - it } ?: Duration.ZERO) < BROWSED -> before.inARow
			else -> true
		}
		last = Started(item.id, series, item.runTimeTicks?.ticks ?: Duration.ZERO, inARow, seen = time)
		return inARow
	}
}

/** Tells [episodes] what the player really plays. */
class EpisodesInARowService(private val episodes: EpisodesInARow) : PlayerService() {
	override suspend fun onInitialize() {
		// Immediate: an episode is known to be over before the next one starts
		state.backendEvents.onEach(::onEvent).launchIn(coroutineScope + Dispatchers.Main.immediate)
		// Left while it still loaded: the player never had it and tells nothing
		manager.queue.entry.onEach { if (it == null) episodes.stopped() }.launchIn(coroutineScope + Dispatchers.Main.immediate)
	}

	internal fun onEvent(event: PlayerBackendEvent) {
		val id = event.eventStream?.queueEntry?.baseItem?.id ?: return
		if (event is PlayerBackendEvent.PlayStateChanged && event.state == PlayState.PLAYING) episodes.playing(id)
		else episodes.stopped(id)
	}
}
