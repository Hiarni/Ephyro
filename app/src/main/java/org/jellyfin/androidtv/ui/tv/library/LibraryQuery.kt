package org.jellyfin.androidtv.ui.tv.library

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.ui.browsing.BrowsingUtils
import org.jellyfin.androidtv.ui.browsing.SortOption
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.artistsApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemDtoQueryResult
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.request.GetAlbumArtistsRequest
import org.jellyfin.sdk.model.api.request.GetArtistsRequest
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import java.util.UUID

/** What a library grid lists: plain items, or the artists or album artists of a music library (Extras.IncludeType). */
enum class LibraryQueryKind(
	/** The query type the launcher gets with a click (photos need one to open the photo player). */
	val queryType: QueryType,
) {
	ITEMS(QueryType.Items),
	ARTISTS(QueryType.Artists),
	ALBUM_ARTISTS(QueryType.AlbumArtists);

	/** Only item grids filter by unwatched, as the old grid showed the chip only for QueryType.Items. */
	val supportsUnwatched: Boolean get() = this == ITEMS

	companion object {
		const val INCLUDE_TYPE_ARTIST = "Artist"
		const val INCLUDE_TYPE_ALBUM_ARTIST = "AlbumArtist"

		/** The kind behind the Extras.IncludeType argument of the music overview (EnhancedBrowseFragment). */
		fun fromIncludeType(includeType: String?): LibraryQueryKind = when (includeType) {
			INCLUDE_TYPE_ARTIST -> ARTISTS
			INCLUDE_TYPE_ALBUM_ARTIST -> ALBUM_ARTISTS
			else -> ITEMS
		}

		/**
		 * Like [fromIncludeType], but only a music library (user view or collection folder) lists artists, as in the old
		 * grid's setupQueries; any other folder lists its items whatever the argument says.
		 */
		fun forFolder(folder: BaseItemDto, includeType: String?): LibraryQueryKind {
			val library = folder.type == BaseItemKind.USER_VIEW || folder.type == BaseItemKind.COLLECTION_FOLDER
			return if (library && folder.collectionType == CollectionType.MUSIC) fromIncludeType(includeType) else ITEMS
		}
	}
}

/** Sorting and filters of a library grid. Genre and letter only last while the library is open; they are never saved. */
data class LibraryQueryState(
	val sort: SortOption,
	val favorites: Boolean = false,
	val unwatched: Boolean = false,
	val genre: String? = null,
	val letter: String? = null,
) {
	/** The item filters for the server; unwatched only where [kind] knows it. Null without filters. */
	fun itemFilters(kind: LibraryQueryKind): Set<ItemFilter>? = buildSet {
		if (favorites) add(ItemFilter.IS_FAVORITE)
		if (unwatched && kind.supportsUnwatched) add(ItemFilter.IS_UNPLAYED)
	}.takeIf { it.isNotEmpty() }

	/** Whether a changed item still belongs in the grid (genre and letter are left to the server, as before). */
	fun matches(item: BaseItemDto, kind: LibraryQueryKind): Boolean =
		item.matchesLibraryFilters(favoritesOnly = favorites, unwatchedOnly = unwatched && kind.supportsUnwatched)

	/** Sort fields for the server: the chosen field, then the name. */
	val sortBy: Set<ItemSortBy> get() = setOf(sort.value, ItemSortBy.SORT_NAME)
}

/** What the filter chips show for a query (the label of [sort] is resolved by the screen). */
data class LibraryChipState(
	val sort: SortOption,
	/** Null hides the unwatched chip (artist grids). */
	val unwatched: Boolean?,
	val favorites: Boolean,
	val genre: String?,
	/** The letter filter and the letter bar only make sense when the grid is sorted by name. */
	val letters: Boolean,
	val activeLetter: String?,
)

fun LibraryQueryState.chips(kind: LibraryQueryKind) = LibraryChipState(
	sort = sort,
	unwatched = unwatched.takeIf { kind.supportsUnwatched },
	favorites = favorites,
	genre = genre,
	letters = sort.value == ItemSortBy.SORT_NAME,
	activeLetter = letter,
)

/** One page of a library query. */
class LibrarySourcePage(
	val items: List<BaseItemDto>,
	/** Number of items on the server for the whole query. */
	val total: Int,
)

/** Loads the pages of one library query. */
fun interface LibrarySource {
	suspend fun page(start: Int, limit: Int): LibrarySourcePage
}

/** Makes the source for a query of [folder]; a new query gets a new source. */
fun interface LibrarySourceFactory {
	fun create(folder: BaseItemDto, kind: LibraryQueryKind, query: LibraryQueryState): LibrarySource
}

/** Loads one item again (after it changed on the server or the user came back to the grid). */
fun interface LibraryItemLoader {
	suspend fun load(id: UUID): BaseItemDto
}

/** The items of [folder] for [query], as the grid asked for them so far (TvLibraryFragment.reload). */
fun libraryItemsRequest(folder: BaseItemDto, query: LibraryQueryState): GetItemsRequest =
	BrowsingUtils.createBrowseGridItemsRequest(folder).copy(
		sortBy = query.sortBy,
		sortOrder = setOf(query.sort.order),
		filters = query.itemFilters(LibraryQueryKind.ITEMS),
		genres = query.genre?.let { setOf(it) },
		nameStartsWith = query.letter,
	)

/** The artists of the music library [folder] for [query]; unwatched does not apply to artists. */
fun libraryArtistsRequest(folder: BaseItemDto, query: LibraryQueryState): GetArtistsRequest =
	BrowsingUtils.createArtistsRequest(folder.id).copy(
		sortBy = query.sortBy,
		sortOrder = setOf(query.sort.order),
		filters = query.itemFilters(LibraryQueryKind.ARTISTS),
		genres = query.genre?.let { setOf(it) },
		nameStartsWith = query.letter,
	)

/** The album artists of the music library [folder] for [query]; unwatched does not apply to artists. */
fun libraryAlbumArtistsRequest(folder: BaseItemDto, query: LibraryQueryState): GetAlbumArtistsRequest =
	BrowsingUtils.createAlbumArtistsRequest(folder.id).copy(
		sortBy = query.sortBy,
		sortOrder = setOf(query.sort.order),
		filters = query.itemFilters(LibraryQueryKind.ALBUM_ARTISTS),
		genres = query.genre?.let { setOf(it) },
		nameStartsWith = query.letter,
	)

/** Pages of a plain item request (without startIndex and limit), loaded on the IO dispatcher. */
fun itemsLibrarySource(api: ApiClient, request: GetItemsRequest) = LibrarySource { start, limit ->
	withContext(Dispatchers.IO) { api.itemsApi.getItems(request.copy(startIndex = start, limit = limit)).content.toPage() }
}

/** The source of a library grid on the server, by [kind]. */
fun createLibrarySource(api: ApiClient, folder: BaseItemDto, kind: LibraryQueryKind, query: LibraryQueryState): LibrarySource =
	when (kind) {
		LibraryQueryKind.ITEMS -> itemsLibrarySource(api, libraryItemsRequest(folder, query))

		LibraryQueryKind.ARTISTS -> {
			val request = libraryArtistsRequest(folder, query)
			LibrarySource { start, limit ->
				withContext(Dispatchers.IO) {
					api.artistsApi.getArtists(request.copy(startIndex = start, limit = limit)).content.toPage()
				}
			}
		}

		LibraryQueryKind.ALBUM_ARTISTS -> {
			val request = libraryAlbumArtistsRequest(folder, query)
			LibrarySource { start, limit ->
				withContext(Dispatchers.IO) {
					api.artistsApi.getAlbumArtists(request.copy(startIndex = start, limit = limit)).content.toPage()
				}
			}
		}
	}

/** Library sources on the server. */
fun apiLibrarySourceFactory(api: ApiClient) = LibrarySourceFactory { folder, kind, query ->
	createLibrarySource(api, folder, kind, query)
}

/** Loads single items from the server on the IO dispatcher. */
fun apiLibraryItemLoader(api: ApiClient) = LibraryItemLoader { id ->
	withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = id).content }
}

private fun BaseItemDtoQueryResult.toPage() = LibrarySourcePage(items, totalRecordCount)
