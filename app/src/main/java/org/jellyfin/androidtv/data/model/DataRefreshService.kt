package org.jellyfin.androidtv.data.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.sdk.model.api.BaseItemDto
import java.time.Instant
import java.util.UUID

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

	/** Whether the server tells of changes at the moment. */
	@Volatile
	var listening = false

	/** The progress, played mark or favorite of the titles [ids] is another one on the server now. */
	fun userDataChanged(ids: Collection<UUID>, at: Instant = Instant.now()) {
		synchronized(changedItems) {
			for (id in ids) {
				changedItems.remove(id)
				changedItems[id] = at
			}
			while (changedItems.size > MAX_CHANGED_ITEMS) changedItems.remove(changedItems.keys.first())
		}
		_userDataUpdates.value = at
	}

	/** Nobody listened to the server until [at]. */
	fun userDataUnheard(at: Instant = Instant.now()) {
		unheardUntil = at
		_userDataUpdates.value = at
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

	/** A playback ended here, the server does not know it yet. */
	fun playbackEnded() {
		stopReported.value = false
	}

	/** The server knows where the playback ended, or can not be told now. */
	fun playbackReported() {
		stopReported.value = true
	}

	/** Until then the server tells the position from before the playback. Not longer than [limit] ms: the report may be lost. */
	suspend fun awaitPlaybackReported(limit: Long = REPORT_WAIT_MS) {
		withTimeoutOrNull(limit) { stopReported.first { it } } ?: playbackReported()
	}

	private companion object {
		const val MAX_CHANGED_ITEMS = 500
		const val REPORT_WAIT_MS = 3_000L
	}
}
