package org.jellyfin.androidtv.ui.tv.library

import org.jellyfin.androidtv.data.model.DataRefreshService
import java.time.Instant
import java.util.UUID

/** What happened elsewhere, as [DataRefreshService] records it (details page, player, favorites, library changes). */
class DataRefreshLibrarySignals(private val service: DataRefreshService) : LibraryRefreshSignals {
	override fun deletedItemId(): UUID? = service.lastDeletedItemId

	override fun takeDeletedItemId(): UUID? = service.lastDeletedItemId.also { service.lastDeletedItemId = null }

	override fun lastChange(): Instant? =
		listOfNotNull(service.lastPlayback, service.lastFavoriteUpdate, service.lastLibraryChange).maxOrNull()
}
