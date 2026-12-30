package org.jellyfin.androidtv.ui.tv.library

import kotlinx.coroutines.flow.Flow
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.model.SeenDeletions
import java.time.Instant
import java.util.UUID

/** What happened elsewhere, as [DataRefreshService] records it (details page, player, favorites, library changes). */
class DataRefreshLibrarySignals(private val service: DataRefreshService) : LibraryRefreshSignals {
	private val deletions = SeenDeletions(service)

	override fun deletedItemId(): UUID? = deletions.id

	override fun takeDeletedItemId(): UUID? = deletions.id.also { deletions.handled() }

	private var asked = Instant.now()

	override val changes: Flow<Any?> get() = service.userDataUpdates

	override suspend fun awaitPlaybackReported() = service.awaitPlaybackReported()

	override fun takeChanges(): LibraryChanges {
		val time = Instant.now()
		return LibraryChanges(service.changedSince(asked), any = service.mayHaveChanged(emptySet(), asked)).also { asked = time }
	}
}
