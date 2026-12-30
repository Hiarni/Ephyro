package org.jellyfin.androidtv.ui.tv.library

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.data.repository.ItemAhead
import org.jellyfin.androidtv.data.repository.ItemListStore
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
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetAlbumArtistsRequest
import org.jellyfin.sdk.model.api.request.GetArtistsRequest
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import java.io.IOException
import java.util.UUID

/** What a library grid lists: plain items, or the artists or album artists of a music library. */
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

		/** The kind behind the include type of the music overview (EnhancedBrowseFragment). */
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

/** Sorting and filters of a library grid. Only sort, favorites and unwatched are saved, the rest lasts while the library is open. */
data class LibraryQueryState(
	val sort: SortOption,
	val favorites: Boolean = false,
	val unwatched: Boolean = false,
	val genre: String? = null,
	val letter: String? = null,
	/** Its first year: 1990. */
	val decade: Int? = null,
	/** Only films in 4K. */
	val uhd: Boolean = false,
	val studio: LibraryStudio? = null,
) {
	/** Whether the library opens like this the next time: these filters only last until the user leaves. */
	val isKept: Boolean get() = genre == null && letter == null && extraFilters == 0

	/** How many filters of the filter chip are on. */
	val extraFilters: Int get() = listOf(decade != null, uhd, studio != null).count { it }

	fun withoutExtraFilters() = copy(decade = null, uhd = false, studio = null)

	/** The item filters for the server; unwatched only where [kind] knows it. Null without filters. */
	fun itemFilters(kind: LibraryQueryKind): Set<ItemFilter>? = buildSet {
		if (favorites) add(ItemFilter.IS_FAVORITE)
		if (unwatched && kind.supportsUnwatched) add(ItemFilter.IS_UNPLAYED)
	}.takeIf { it.isNotEmpty() }

	/** Whether a changed item still belongs in the grid (the others are left to the server, as before). */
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
	val decade: Int?,
	val uhd: Boolean,
	val studio: LibraryStudio?,
	/** How many of [decade], [uhd] and [studio] are on. */
	val extraFilters: Int,
)

fun LibraryQueryState.chips(kind: LibraryQueryKind) = LibraryChipState(
	sort = sort,
	unwatched = unwatched.takeIf { kind.supportsUnwatched },
	favorites = favorites,
	genre = genre,
	letters = sort.value == ItemSortBy.SORT_NAME,
	activeLetter = letter,
	decade = decade,
	uhd = uhd,
	studio = studio,
	extraFilters = extraFilters,
)

/** One page of a library query. */
class LibrarySourcePage(
	val items: List<BaseItemDto>,
	/** Number of items on the server for the whole query. */
	val total: Int,
)

/**
 * Sort names to count within (Jellyfin's nameLessThan and nameStartsWithOrGreater, compared with the lower case sort
 * name on the server). Null bounds are open.
 */
data class LibraryNameRange(
	val lessThan: String? = null,
	val startsWithOrGreater: String? = null,
)

/** The letters of the letter bar when none are given (R.string.byletter_letters in English). */
const val LIBRARY_LETTERS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"

/**
 * The items of a name sorted grid that come before the first title starting with [letter] (the letter bar jumps
 * there), as a range for [LibrarySource.count]; null for the start. Ascending these are the names below the letter,
 * descending the names from the next letter on. [ALL_LETTERS] stands for digits and signs: ascending they come first
 * (the start), descending last, after every name from the lowest letter of the bar's [alphabet] on (with no such title
 * that is the last one). The server compares lower case sort names, so the bounds are lower case; a letter outside the
 * plain code point order of the server (Ñ, Ё) may land a little off.
 */
fun libraryLetterRange(letter: String, order: SortOrder, alphabet: String = LIBRARY_LETTERS): LibraryNameRange? {
	if (letter.isEmpty()) return null
	if (letter == ALL_LETTERS) {
		if (order != SortOrder.DESCENDING) return null
		val lowest = alphabet.lowercase().filterNot(Char::isWhitespace).minOrNull() ?: return null
		return LibraryNameRange(startsWithOrGreater = lowest.toString())
	}
	val bound = letter.lowercase()
	return if (order == SortOrder.DESCENDING) {
		LibraryNameRange(startsWithOrGreater = bound.dropLast(1) + (bound.last() + 1))
	} else {
		LibraryNameRange(lessThan = bound)
	}
}

/** Loads the pages of one library query. */
fun interface LibrarySource {
	suspend fun page(start: Int, limit: Int): LibrarySourcePage

	/** Number of items of the query whose sort name lies in [range]; null when this source can not count. */
	suspend fun count(range: LibraryNameRange): Int? = null

	/**
	 * The sort name (else the name) of every item of the query in its order, asked for with as little as the server
	 * can send (the letter index, [LibraryLetterIndex]); null when this source can not.
	 */
	suspend fun sortNames(): List<String>? = null
}

/** Makes the source for a query of [folder]; a new query gets a new source. */
fun interface LibrarySourceFactory {
	fun create(folder: BaseItemDto, kind: LibraryQueryKind, query: LibraryQueryState): LibrarySource
}

/** The first cards of a library as they were at the last visit, so it shows them at once. */
interface LibraryFirstCards {
	suspend fun read(): List<BaseItemDto>?
	suspend fun write(items: List<BaseItemDto>)

	object None : LibraryFirstCards {
		override suspend fun read(): List<BaseItemDto>? = null
		override suspend fun write(items: List<BaseItemDto>) = Unit
	}
}

/** Enough for the first screen, also with small covers. */
const val FIRST_CARDS = 60

/** The first cards of the library [folder] in [store]. */
class StoredFirstCards(private val store: ItemListStore, folder: UUID, kind: LibraryQueryKind) : LibraryFirstCards {
	// Taken when the library opens: the answer belongs to the user of then
	private val key = store.key("library $folder $kind")

	override suspend fun read() = key?.let { store.read(it) }

	override suspend fun write(items: List<BaseItemDto>) {
		if (key != null) store.write(key, items, FIRST_CARDS)
	}
}

/** The home screen has to come first: only then the libraries are read. */
private const val READ_AHEAD_DELAY_MS = 3_000L

/** Reads the first cards of the [libraries] into the memory of [store], so opening one does not wait for the disk. */
suspend fun readLibrariesAhead(store: ItemListStore, libraries: Collection<BaseItemDto>) {
	delay(READ_AHEAD_DELAY_MS)
	for (library in libraries) StoredFirstCards(store, library.id, LibraryQueryKind.ITEMS).read()
}

/** Loads one item again (after it changed on the server or the user came back to the grid). */
fun interface LibraryItemLoader {
	suspend fun load(id: UUID): BaseItemDto
}

/**
 * The fields every page of a library grid asks for, only what the grid shows: the card (image ratio, counts for the
 * subtitle and whether a folder can play), the info row of the header (counts, run time of series and albums), the
 * letter bar (the sort name: it marks and jumps by the start letter as the server sorts, without articles such as "The")
 * and opening a folder (its display preferences). The media details of the header (resolution, range, sound) come for
 * the selected title alone ([LibraryMediaDetailsLoader]); details, playback and the card menu load the item again.
 * Left out from the usual fields (ItemRepository.itemFields) are those that cost the server work per item or make the
 * answer big and that the grid never reads: the media sources with all their streams (the biggest part of an answer by
 * far), chapters and trickplay (a lookup per item), the media streams, overview, taglines, genres, path, date added,
 * channel info, delete right and the number of sources.
 */
val LIBRARY_GRID_FIELDS: Set<ItemFields> = setOf(
	ItemFields.SORT_NAME,
	ItemFields.PRIMARY_IMAGE_ASPECT_RATIO,
	ItemFields.CHILD_COUNT,
	ItemFields.ITEM_COUNTS,
	ItemFields.CUMULATIVE_RUN_TIME_TICKS,
	ItemFields.DISPLAY_PREFERENCES_ID,
)

/** The items of [folder] for [query], as the grid asked for them so far (TvLibraryPage.reload). */
fun libraryItemsRequest(folder: BaseItemDto, query: LibraryQueryState): GetItemsRequest =
	BrowsingUtils.createBrowseGridItemsRequest(folder).run {
		copy(
			sortBy = query.sortBy,
			sortOrder = setOf(query.sort.order),
			filters = query.itemFilters(LibraryQueryKind.ITEMS),
			genres = query.genre?.let { setOf(it) },
			years = query.decade?.let(::decadeYears),
			is4k = true.takeIf { query.uhd },
			studioIds = query.studio?.let { setOf(it.id) },
			nameStartsWith = query.letter,
			fields = LIBRARY_GRID_FIELDS,
		)
	}

/** The artists of the music library [folder] for [query]; unwatched does not apply to artists. */
fun libraryArtistsRequest(folder: BaseItemDto, query: LibraryQueryState): GetArtistsRequest =
	BrowsingUtils.createArtistsRequest(folder.id).run {
		copy(
			sortBy = query.sortBy,
			sortOrder = setOf(query.sort.order),
			filters = query.itemFilters(LibraryQueryKind.ARTISTS),
			genres = query.genre?.let { setOf(it) },
			nameStartsWith = query.letter,
			fields = LIBRARY_GRID_FIELDS,
		)
	}

/** The album artists of the music library [folder] for [query]; unwatched does not apply to artists. */
fun libraryAlbumArtistsRequest(folder: BaseItemDto, query: LibraryQueryState): GetAlbumArtistsRequest =
	BrowsingUtils.createAlbumArtistsRequest(folder.id).run {
		copy(
			sortBy = query.sortBy,
			sortOrder = setOf(query.sort.order),
			filters = query.itemFilters(LibraryQueryKind.ALBUM_ARTISTS),
			genres = query.genre?.let { setOf(it) },
			nameStartsWith = query.letter,
			fields = LIBRARY_GRID_FIELDS,
		)
	}

/**
 * A source on the server: [query] asks for one part of the query (start, limit, and a name range to count in or null),
 * [names] for the light list of every item, on the IO dispatcher. A count asks for one item and reads the total, which
 * the server counts before paging.
 */
private fun serverLibrarySource(
	names: suspend () -> BaseItemDtoQueryResult,
	query: suspend (start: Int, limit: Int, range: LibraryNameRange?) -> BaseItemDtoQueryResult,
) = object : LibrarySource {
	override suspend fun page(start: Int, limit: Int) = withContext(Dispatchers.IO) { query(start, limit, null).toPage() }

	override suspend fun count(range: LibraryNameRange): Int =
		withContext(Dispatchers.IO) { query(0, 1, range).totalRecordCount }

	override suspend fun sortNames(): List<String> =
		withContext(Dispatchers.IO) { names().items.map { libraryIndexName(it.sortName, it.name) } }
}

/** What the letter index asks for: every item, only the sort name besides what the server always sends. */
private val LETTER_INDEX_FIELDS = setOf(ItemFields.SORT_NAME)

/** The letter index of [this] request: every item in its order, without images, user data, other fields or a total. */
fun GetItemsRequest.libraryNames(): GetItemsRequest = copy(
	startIndex = null,
	limit = null,
	fields = LETTER_INDEX_FIELDS,
	enableImages = false,
	enableUserData = false,
	enableTotalRecordCount = false,
)

/** The letter index of [this] request: every item in its order, without images, user data, other fields or a total. */
fun GetArtistsRequest.libraryNames(): GetArtistsRequest = copy(
	startIndex = null,
	limit = null,
	fields = LETTER_INDEX_FIELDS,
	enableImages = false,
	enableUserData = false,
	enableTotalRecordCount = false,
)

/** The letter index of [this] request: every item in its order, without images, user data, other fields or a total. */
fun GetAlbumArtistsRequest.libraryNames(): GetAlbumArtistsRequest = copy(
	startIndex = null,
	limit = null,
	fields = LETTER_INDEX_FIELDS,
	enableImages = false,
	enableUserData = false,
	enableTotalRecordCount = false,
)

/** One part of [this] request: a page, or with [range] a count of the names in it (one item, no images). */
fun GetItemsRequest.libraryPart(start: Int, limit: Int, range: LibraryNameRange?): GetItemsRequest =
	if (range == null) copy(startIndex = start, limit = limit)
	else copy(
		startIndex = start,
		limit = limit,
		nameLessThan = range.lessThan,
		nameStartsWithOrGreater = range.startsWithOrGreater,
		enableImages = false,
		enableTotalRecordCount = true,
	)

/** One part of [this] request: a page, or with [range] a count of the names in it (one item, no images). */
fun GetArtistsRequest.libraryPart(start: Int, limit: Int, range: LibraryNameRange?): GetArtistsRequest =
	if (range == null) copy(startIndex = start, limit = limit)
	else copy(
		startIndex = start,
		limit = limit,
		nameLessThan = range.lessThan,
		nameStartsWithOrGreater = range.startsWithOrGreater,
		enableImages = false,
		enableTotalRecordCount = true,
	)

/** One part of [this] request: a page, or with [range] a count of the names in it (one item, no images). */
fun GetAlbumArtistsRequest.libraryPart(start: Int, limit: Int, range: LibraryNameRange?): GetAlbumArtistsRequest =
	if (range == null) copy(startIndex = start, limit = limit)
	else copy(
		startIndex = start,
		limit = limit,
		nameLessThan = range.lessThan,
		nameStartsWithOrGreater = range.startsWithOrGreater,
		enableImages = false,
		enableTotalRecordCount = true,
	)

/** Pages of a plain item request (without startIndex and limit), loaded on the IO dispatcher. */
fun itemsLibrarySource(api: ApiClient, request: GetItemsRequest): LibrarySource = serverLibrarySource(
	names = { api.itemsApi.getItems(request.libraryNames()).content },
) { start, limit, range ->
	api.itemsApi.getItems(request.libraryPart(start, limit, range)).content
}

/** The source of a library grid on the server, by [kind]. */
fun createLibrarySource(api: ApiClient, folder: BaseItemDto, kind: LibraryQueryKind, query: LibraryQueryState): LibrarySource =
	when (kind) {
		LibraryQueryKind.ITEMS -> itemsLibrarySource(api, libraryItemsRequest(folder, query))

		LibraryQueryKind.ARTISTS -> {
			val request = libraryArtistsRequest(folder, query)
			serverLibrarySource(names = { api.artistsApi.getArtists(request.libraryNames()).content }) { start, limit, range ->
				api.artistsApi.getArtists(request.libraryPart(start, limit, range)).content
			}
		}

		LibraryQueryKind.ALBUM_ARTISTS -> {
			val request = libraryAlbumArtistsRequest(folder, query)
			serverLibrarySource(names = { api.artistsApi.getAlbumArtists(request.libraryNames()).content }) { start, limit, range ->
				api.artistsApi.getAlbumArtists(request.libraryPart(start, limit, range)).content
			}
		}
	}

/** Library sources on the server. */
fun apiLibrarySourceFactory(api: ApiClient) = LibrarySourceFactory { folder, kind, query ->
	createLibrarySource(api, folder, kind, query)
}

/**
 * Loads the media details the header of a library grid shows for the selected title: its first media source with the
 * streams (resolution, range, sound, subtitles); null when it has none.
 */
fun interface LibraryMediaDetailsLoader {
	suspend fun load(id: UUID): MediaSourceInfo?
}

/** The media details of the title [ahead] loads for its details page; fails when it did not come, so they are asked for again. */
fun aheadMediaDetailsLoader(ahead: ItemAhead) = LibraryMediaDetailsLoader { id ->
	val item = ahead.item(id) ?: throw IOException("The title was not loaded")
	item.mediaSources?.firstOrNull()
}

/** Loads single items from the server on the IO dispatcher. */
fun apiLibraryItemLoader(api: ApiClient) = LibraryItemLoader { id ->
	withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = id).content }
}

private fun BaseItemDtoQueryResult.toPage() = LibrarySourcePage(items, totalRecordCount)
