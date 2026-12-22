package org.jellyfin.androidtv.ui.tv.library

import org.jellyfin.androidtv.preference.LibraryPreferences
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import java.util.concurrent.ConcurrentHashMap

/**
 * The display preferences of a library grid on the server, through [PreferencesRepository] (keys of [LibraryPreferences],
 * client jellyfin-androidtv, shared with the official app). A failed load gives null and leaves nothing to save with: the
 * values on the server stay as they are.
 */
class LibrarySettingsRepositoryAccess(private val repository: PreferencesRepository) : LibrarySettingsAccess {
	// The stores loaded so far: saving writes into the very store the settings dialog of the grid uses as well
	private val stores = ConcurrentHashMap<String, LibraryPreferences>()

	override suspend fun load(preferencesId: String): LibrarySettings? {
		val store = repository.loadLibraryPreferencesOrNull(preferencesId) ?: return null
		stores[preferencesId] = store
		return store.toLibrarySettings()
	}

	override fun saveFilters(preferencesId: String, favorites: Boolean, unwatched: Boolean, sortBy: ItemSortBy, sortOrder: SortOrder) {
		val store = stores[preferencesId] ?: return
		store[LibraryPreferences.filterFavoritesOnly] = favorites
		store[LibraryPreferences.filterUnwatchedOnly] = unwatched
		store[LibraryPreferences.sortBy] = sortBy
		store[LibraryPreferences.sortOrder] = sortOrder
		// In the background and one after another: a quick second change waits for the first and the last one wins
		repository.commitLibraryPreferences(store)
	}
}

/**
 * The part of the library preferences that shapes the grid (image type, size, direction) as it is now, also after the
 * settings dialog changed it. Locally changed values of a library whose preferences could not be loaded are kept in the
 * repository's shared store with defaults, so the grid shows them as well.
 */
suspend fun PreferencesRepository.loadLibraryLayoutSettings(preferencesId: String): LibrarySettings =
	loadLibraryPreferences(preferencesId).toLibrarySettings()
