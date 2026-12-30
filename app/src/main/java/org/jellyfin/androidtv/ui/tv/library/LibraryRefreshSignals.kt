package org.jellyfin.androidtv.ui.tv.library

import kotlinx.coroutines.flow.Flow
import java.util.UUID

/**
 * What happened elsewhere while the grid was hidden (DataRefreshService). The grid reads it when it is shown again
 * (pull), never while it is hidden.
 */
interface LibraryRefreshSignals {
	/**
	 * The item deleted last (details page) while this grid is open, or null once it was taken.
	 */
	fun deletedItemId(): UUID?

	/** The item deleted last, or null. This grid does not get it again; other screens that show it still do. */
	fun takeDeletedItemId(): UUID?

	/** Emits when the progress, played mark or favorite of a title changed, once at the start. */
	val changes: Flow<Any?>

	/** Waits a moment for the server to know the playback that ended here last. */
	suspend fun awaitPlaybackReported()

	/** What changed since this was asked last. */
	fun takeChanges(): LibraryChanges
}

/** The titles known to have changed; [any] other one may have too when nobody listened for a while. */
data class LibraryChanges(val items: Set<UUID>, val any: Boolean)
