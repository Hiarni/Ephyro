package org.jellyfin.androidtv.data.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.util.sdk.stoppedAt
import org.jellyfin.sdk.model.api.BaseItemDto
import java.time.Duration as JavaDuration
import java.time.Instant
import java.util.UUID
import kotlin.time.Duration

/** The last deletion for one screen that made this when it opened: what was deleted before never was on it. */
class SeenDeletions(private val service: DataRefreshService) {
	private var seen = service.deletions

	val id: UUID? get() = service.lastDeletedItemId.takeIf { service.deletions != seen }

	fun handled() {
		seen = service.deletions
	}
}

class DataRefreshService {
	/** The item deleted last. It stays: every screen that shows it has to drop it, not only the first one. */
	var lastDeletedItemId: UUID? = null
		set(value) {
			field = value
			deletions++
		}

	/** Tells one deletion from the next, also of the same item. */
	var deletions = 0
		private set

	/** The recording of [program] was [cancelled], or planned: then it must not vanish from a list because of an earlier cancellation. */
	fun recordingChanged(program: UUID, cancelled: Boolean) {
		if (cancelled) lastDeletedItemId = program
		else if (lastDeletedItemId == program) lastDeletedItemId = null
	}
	var lastPlayback: Instant? = null
	var lastMoviePlayback: Instant? = null
	var lastTvPlayback: Instant? = null
	var lastLibraryChange: Instant? = null
	var lastFavoriteUpdate: Instant? = null

	/** A title was put on a playlist, on any page. */
	var lastPlaylistAddition: Instant? = null

	private val _userDataUpdates = MutableStateFlow<Instant?>(null)

	/** [lastUserDataUpdate] as it changes, for the pages on the screen. */
	val userDataUpdates: StateFlow<Instant?> = _userDataUpdates.asStateFlow()

	/** The server told of a changed played state or favorite, or may have while nobody listened. */
	val lastUserDataUpdate: Instant? get() = _userDataUpdates.value
	var lastPlayedItem: BaseItemDto? = null

	/** When each title changed last, the oldest first. */
	private val changedItems = LinkedHashMap<UUID, Instant>()

	/** Nobody listened until then: any title may have changed. */
	@Volatile
	private var unheardUntil: Instant? = null

	/** The progress, played mark or favorite of the titles [ids] is another one on the server now. */
	fun userDataChanged(ids: Collection<UUID>, at: Instant = Instant.now()) {
		synchronized(changedItems) {
			for (id in ids) {
				changedItems.remove(id)
				changedItems[id] = at
			}
			while (changedItems.size > MAX_CHANGED_ITEMS) changedItems.remove(changedItems.keys.first())
		}
		tell(at)
	}

	/** Two changes in the same tick of the clock are still two. */
	private fun tell(at: Instant) = _userDataUpdates.update { last -> if (last == at) at.plusNanos(1) else at }

	/** Nobody listened to the server until [at]. */
	fun userDataUnheard(at: Instant = Instant.now()) {
		unheardUntil = at
		tell(at)
	}

	/** The titles known to have changed after [time]. */
	fun changedSince(time: Instant): Set<UUID> = synchronized(changedItems) { changedItems.filterValues { it.isAfter(time) }.keys.toSet() }

	/** Whether one of the titles [ids] changed after [time], or may have while nobody listened. */
	fun mayHaveChanged(ids: Set<UUID>, time: Instant): Boolean = unheardUntil?.isAfter(time) == true || changedSince(time).any { it in ids }

	/** Whether anything was played, marked, added or removed after [time]. */
	fun anythingSince(time: Instant): Boolean =
		listOf(lastPlayback, lastMoviePlayback, lastTvPlayback, lastFavoriteUpdate, lastUserDataUpdate, lastLibraryChange)
			.any { it?.isAfter(time) == true }

	private val stopReported = MutableStateFlow(true)

	/** Where a title was stopped here, and when the server knew. */
	private class Stopped(val item: UUID, val position: Duration, val episode: Boolean, val at: Instant, val toldAt: Instant? = null)

	@Volatile
	private var stopped: Stopped? = null

	/** A playback, maybe of an [episode], ended here at [position], the server does not know it yet. */
	fun playbackEnded(item: UUID? = null, position: Duration? = null, at: Instant = Instant.now(), episode: Boolean = false) {
		stopped = if (item == null || position == null) null else Stopped(item, position, episode, at)
		stopReported.value = false
	}

	/**
	 * [item] as the server had it when it was asked at [asked], at the position it was stopped here in case the server could
	 * not know that then.
	 */
	fun withOwnPosition(item: BaseItemDto, asked: Instant, now: Instant = Instant.now()): BaseItemDto {
		val own = notKnownAt(asked, now)?.takeIf { it.item == item.id } ?: return item
		return item.stoppedAt(own.position)
	}

	/**
	 * Whether [next], the next episode as the server told when it was asked at [asked], still is the next one. Not after it was
	 * watched to its end or marked, or another one was watched.
	 */
	fun isStillNext(next: BaseItemDto, asked: Instant, now: Instant = Instant.now()): Boolean {
		val own = notKnownAt(asked, now)
		return when {
			own?.item == next.id -> (next.stoppedAt(own.position).userData?.playbackPositionTicks ?: 0L) > 0L
			own?.episode == true -> false
			else -> lastTvPlayback?.isAfter(asked) != true && next.id !in changedSince(asked)
		}
	}

	private fun notKnownAt(asked: Instant, now: Instant): Stopped? = stopped?.takeIf { own ->
		if (own.toldAt == null) JavaDuration.between(own.at, now) <= UNREPORTED_FOR else asked.isBefore(own.toldAt)
	}

	/** Marked as watched or not, or its position deleted by hand: that counts from now on. */
	fun forgetPosition(item: UUID) {
		if (stopped?.item == item) stopped = null
	}

	/** Somebody else signed in. */
	fun forgetPlayback() {
		stopped = null
	}

	/** The server was told where the playback of [item] ended; without an item it can not be told now. */
	fun playbackReported(item: UUID? = null, at: Instant = Instant.now()) {
		stopped?.takeIf { it.item == item && it.toldAt == null }?.let { stopped = Stopped(it.item, it.position, it.episode, it.at, at) }
		stopReported.value = true
	}

	/** Until then the server tells the position from before the playback. Not longer than [limit] ms: the report may be lost. */
	suspend fun awaitPlaybackReported(limit: Long = REPORT_WAIT_MS) {
		val told = withTimeoutOrNull(limit) { stopReported.first { it } }
		// Nobody else waits as long again
		if (told == null && limit >= REPORT_WAIT_MS) playbackReported()
	}

	private companion object {
		const val MAX_CHANGED_ITEMS = 500
		const val REPORT_WAIT_MS = 3_000L

		/** Later the title may have been watched further elsewhere. */
		val UNREPORTED_FOR: JavaDuration = JavaDuration.ofMinutes(5)
	}
}
