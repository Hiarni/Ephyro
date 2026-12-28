package org.jellyfin.androidtv.ui.tv.library

import org.jellyfin.androidtv.constant.CardTitles
import org.jellyfin.androidtv.constant.GridDirection
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.constant.PosterSize
import org.jellyfin.androidtv.preference.LibraryPreferences
import org.jellyfin.androidtv.ui.browsing.SortOption
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder

/**
 * The display preferences of one library as the grid needs them. The defaults are those of [LibraryPreferences]; they
 * stand in locally when the preferences could not be loaded.
 */
data class LibrarySettings(
	/** Null when the server holds a sort field the app does not know. */
	val sortBy: ItemSortBy? = ItemSortBy.SORT_NAME,
	val sortOrder: SortOrder = SortOrder.ASCENDING,
	val favorites: Boolean = false,
	val unwatched: Boolean = false,
	val imageType: ImageType = ImageType.POSTER,
	val posterSize: PosterSize = PosterSize.MED,
	val posterScale: Int = 100,
	val gridDirection: GridDirection = GridDirection.HORIZONTAL,
	val titles: CardTitles = CardTitles.AUTO,
) {
	/** The sort option of [choices] for [sortBy] in the stored direction; an unknown or missing field falls back to the name. */
	fun sortOption(choices: List<SortOption>): SortOption =
		choices.firstOrNull { it.value == sortBy }?.copy(order = sortOrder)
			?: choices.firstOrNull { it.value == ItemSortBy.SORT_NAME }
			?: choices.first()
}

/** Reads the grid's part of loaded library preferences. */
fun LibraryPreferences.toLibrarySettings() = LibrarySettings(
	sortBy = get(LibraryPreferences.sortBy),
	sortOrder = get(LibraryPreferences.sortOrder),
	favorites = get(LibraryPreferences.filterFavoritesOnly),
	unwatched = get(LibraryPreferences.filterUnwatchedOnly),
	imageType = get(LibraryPreferences.imageType),
	posterSize = get(LibraryPreferences.posterSize),
	posterScale = get(LibraryPreferences.posterScale),
	gridDirection = get(LibraryPreferences.gridDirection),
	titles = get(LibraryPreferences.cardTitles),
)

/** Loads and saves the display preferences of a library (on the server, under the shared client name). */
interface LibrarySettingsAccess {
	/** The preferences stored under [preferencesId], or null when they could not be loaded. */
	suspend fun load(preferencesId: String): LibrarySettings?

	/**
	 * Saves sorting and the favorites and unwatched filters. Returns at once: the save runs beyond the screen and the last
	 * change wins. Never called after a failed [load], so a server that was unreachable keeps its values.
	 */
	fun saveFilters(preferencesId: String, favorites: Boolean, unwatched: Boolean, sortBy: ItemSortBy, sortOrder: SortOrder)
}
