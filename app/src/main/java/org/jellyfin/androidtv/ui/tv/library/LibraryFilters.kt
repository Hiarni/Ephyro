package org.jellyfin.androidtv.ui.tv.library

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.filterApi
import org.jellyfin.sdk.api.client.extensions.studiosApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import java.util.UUID

private const val YEARS_IN_DECADE = 10

/** What the filter chip offers besides played, favorites and genre. */
enum class LibraryFilter { DECADE, UHD, STUDIO }

data class LibraryStudio(val id: UUID, val name: String)

/** The filters that make sense in [folder]; none hides the chip. Only films have a resolution themselves, a series has none. */
fun libraryFilters(folder: BaseItemDto, kind: LibraryQueryKind): List<LibraryFilter> {
	val library = folder.type == BaseItemKind.USER_VIEW || folder.type == BaseItemKind.COLLECTION_FOLDER
	if (!library || kind != LibraryQueryKind.ITEMS) return emptyList()
	return when (folder.collectionType) {
		CollectionType.MOVIES -> listOf(LibraryFilter.DECADE, LibraryFilter.UHD, LibraryFilter.STUDIO)
		CollectionType.TVSHOWS -> listOf(LibraryFilter.DECADE, LibraryFilter.STUDIO)
		CollectionType.MUSIC -> listOf(LibraryFilter.DECADE)
		else -> emptyList()
	}
}

/** The years of the decade that starts with [decade], for the server. */
fun decadeYears(decade: Int): Set<Int> = (decade until decade + YEARS_IN_DECADE).toSet()

/** The decades of [years], the newest first. */
fun decadesOf(years: Collection<Int>): List<Int> =
	years.filter { it > 0 }.map { it - it % YEARS_IN_DECADE }.distinct().sortedDescending()

suspend fun loadLibraryDecades(api: ApiClient, folder: BaseItemDto, types: Collection<BaseItemKind>): List<Int> = withContext(Dispatchers.IO) {
	decadesOf(api.filterApi.getQueryFiltersLegacy(parentId = folder.id, includeItemTypes = types).content.years.orEmpty())
}

suspend fun loadLibraryStudios(api: ApiClient, folder: BaseItemDto, types: Collection<BaseItemKind>): List<LibraryStudio> = withContext(Dispatchers.IO) {
	api.studiosApi.getStudios(parentId = folder.id, includeItemTypes = types, enableImages = false, enableTotalRecordCount = false).content.items
		.mapNotNull { studio -> studio.name?.takeIf { it.isNotBlank() }?.let { LibraryStudio(studio.id, it) } }
		.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
}
