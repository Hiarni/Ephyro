package org.jellyfin.androidtv.ui.tv.library

import java.time.Instant
import java.util.UUID

/**
 * What happened elsewhere while the grid was hidden (DataRefreshService). The grid reads it when it is shown again
 * (pull), never while it is hidden.
 */
interface LibraryRefreshSignals {
	/**
	 * The item deleted last (details page), or null; does not reset it (adapters read DataRefreshService.lastDeletedItemId
	 * as it is). The grid looks first and takes the id only when the card is in it, so a deletion it does not show stays
	 * for the row screens that remove it after their own match (home, movie/series/music start pages).
	 */
	fun deletedItemId(): UUID?

	/** The item deleted last, or null, and resets it so no other screen removes it again. */
	fun takeDeletedItemId(): UUID?

	/**
	 * The newest of the last playback, favorite change and library change, or null. The grid does not reload on it
	 * (the old grid had no change triggers either); it is there for screens that reload whole lists.
	 */
	fun lastChange(): Instant?
}
