package org.jellyfin.androidtv.ui.tv.library

import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.model.SeenDeletions
import java.time.Instant
import java.util.UUID

/** What happened elsewhere, as [DataRefreshService] records it (details page, player, favorites, library changes). */
class DataRefreshLibrarySignals(private val service: DataRefreshService) : LibraryRefreshSignals {
	private val deletions = SeenDeletions(service)

	override fun deletedItemId(): UUID? = deletions.id

	override fun takeDeletedItemId(): UUID? = deletions.id.also { deletions.handled() }

	override fun lastChange(): Instant? =
		listOfNotNull(service.lastPlayback, service.lastFavoriteUpdate, service.lastLibraryChange).maxOrNull()
}
