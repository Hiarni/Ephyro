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
	// Per library the store the last load handed out, the very store the settings dialog of the grid uses as well: the
	// loaded one, or while loading fails the repository's shared store with defaults (which never saves)
	private val stores = ConcurrentHashMap<String, LibraryPreferences>()

	override suspend fun load(preferencesId: String): LibrarySettings? {
		val store = repository.loadLibraryPreferences(preferencesId)
		stores[preferencesId] = store
		return if (store.isLoaded) store.toLibrarySettings() else null
	}

	override fun saveFilters(preferencesId: String, favorites: Boolean, unwatched: Boolean, sortBy: ItemSortBy, sortOrder: SortOrder) {
		val store = stores[preferencesId]?.takeIf { it.isLoaded } ?: return
		store[LibraryPreferences.filterFavoritesOnly] = favorites
		store[LibraryPreferences.filterUnwatchedOnly] = unwatched
		store[LibraryPreferences.sortBy] = sortBy
		store[LibraryPreferences.sortOrder] = sortOrder
		// In the background and one after another: a quick second change waits for the first and the last one wins
		repository.commitLibraryPreferences(store)
	}

	/**
	 * The library preferences as they are now, read from memory without a request and without waiting for a save that
	 * is still running: the settings dialog and the settings pages set their values in this store before saving it. Also
	 * while the preferences can't be loaded, so grid and dialog show the same local values. Null when [load] never ran.
	 */
	fun current(preferencesId: String): LibrarySettings? = stores[preferencesId]?.toLibrarySettings()
}
