package org.jellyfin.androidtv.data.model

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

	/** The server told of a changed played state or favorite, or may have while nobody listened. */
	var lastUserDataUpdate: Instant? = null
	var lastPlayedItem: BaseItemDto? = null
}
