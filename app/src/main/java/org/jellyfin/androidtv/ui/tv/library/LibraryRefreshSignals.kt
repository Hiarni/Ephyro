package org.jellyfin.androidtv.ui.tv.library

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
}
