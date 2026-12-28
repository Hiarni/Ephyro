package org.jellyfin.androidtv.ui.playback

import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * Pauses playback after a chosen time or at the end of the current item. The timer outlives the
 * player screen, so it keeps counting when the next episode starts on its own.
 */
object SleepTimer {
	/** A deadline older than this is from an earlier evening and is dropped instead of pausing. */
	private val STALE_AFTER: Duration = Duration.ofMinutes(5)

	val CHOICES_MINUTES = listOf(15, 30, 45, 60, 90)

	var deadline: Instant? = null
		private set

	/** The item at whose end playback stops, or null. */
	var endOfItemId: UUID? = null
		private set

	val isActive get() = deadline != null || endOfItemId != null

	fun start(minutes: Int, now: Instant = Instant.now()) {
		deadline = now.plus(Duration.ofMinutes(minutes.toLong()))
		endOfItemId = null
	}

	fun stopAtEndOf(itemId: UUID) {
		deadline = null
		endOfItemId = itemId
	}

	/** The title of [itemId] goes on in [nextId]: so does the timer set to its end. */
	fun moveEnd(itemId: UUID?, nextId: UUID) {
		if (endOfItemId != null && endOfItemId == itemId) endOfItemId = nextId
	}

	fun clear() {
		deadline = null
		endOfItemId = null
	}

	/** True once when the timer runs out; the timer is cleared then. */
	fun consumeIfDue(now: Instant = Instant.now()): Boolean {
		val deadline = deadline ?: return false
		if (now.isBefore(deadline)) return false

		clear()
		return Duration.between(deadline, now) < STALE_AFTER
	}

	/** True when playback should stop instead of moving on after [itemId] ended; the timer is cleared then. */
	fun consumeAtEndOf(itemId: UUID?): Boolean {
		val endOfItemId = endOfItemId ?: return false
		clear()
		return endOfItemId == itemId
	}
}
