package org.jellyfin.androidtv.ui.tv.library

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.tv.card.CardListStyle
import org.jellyfin.androidtv.ui.tv.card.CardModel
import org.jellyfin.androidtv.ui.tv.card.CardModelFactory
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import timber.log.Timber
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException

/** One card of a library grid: the row item (for clicks, header and menu) and its finished card model. */
class LibraryEntry(val item: BaseItemDto, val row: BaseItemDtoBaseRowItem, val model: CardModel) {
	val id: UUID get() = item.id
}

/** Turns an item into a grid card with the lazy layout key [key]; runs off the main thread. */
fun interface LibraryEntryFactory {
	fun create(item: BaseItemDto, key: String): LibraryEntry
}

/** Grid cards from [factory] in [style] (static height, as the leanback grid). */
fun cardLibraryEntryFactory(factory: CardModelFactory, style: CardListStyle) = LibraryEntryFactory { item, key ->
	val row = BaseItemDtoBaseRowItem(item, staticHeight = true)
	LibraryEntry(item, row, factory.create(row, style, key))
}

/** Whether [this] still belongs in a grid filtered to favorites and/or unwatched items (after it changed). */
fun BaseItemDto.matchesLibraryFilters(favoritesOnly: Boolean, unwatchedOnly: Boolean): Boolean =
	(!favoritesOnly || userData?.isFavorite == true) && (!unwatchedOnly || userData?.played != true)

data class LibraryPage(
	val entries: List<LibraryEntry> = emptyList(),
	/** Number of items on the server for the current query, -1 while unknown. */
	val total: Int = -1,
	val loading: Boolean = false,
	val error: Throwable? = null,
	/** Counts every new query (sorting, filter, letter): the grid goes back to the start when it changes. */
	val generation: Int = 0,
) {
	val fullyLoaded: Boolean get() = total >= 0 && entries.size >= total
}

/**
 * Loads the items of a library grid page by page (100 at a time, like the leanback grid) and turns them into card
 * models off the main thread. Only one page loads at a time; the answer of an outdated query is dropped. Items the
 * server sends twice (the order changed between two pages) are left out, so keys stay unique. A page that failed is
 * tried again on the next step near the end, as the leanback adapter did.
 */
class LibraryPager(
	private val entryFactory: LibraryEntryFactory,
	private val scope: CoroutineScope,
	private val pageSize: Int = PAGE_SIZE,
	/** Where the cards are built (Dispatchers.Default; tests pass their own). */
	private val workContext: CoroutineContext = Dispatchers.Default,
) {
	/** Item grids straight from the server with cards from [factory] in [style] (the first compose grid). */
	constructor(
		api: ApiClient,
		factory: CardModelFactory,
		style: CardListStyle,
		scope: CoroutineScope,
		pageSize: Int = PAGE_SIZE,
	) : this(cardLibraryEntryFactory(factory, style), scope, pageSize) {
		this.api = api
	}

	private var api: ApiClient? = null

	private val _state = MutableStateFlow(LibraryPage())
	val state: StateFlow<LibraryPage> = _state.asStateFlow()

	private var source: LibrarySource? = null
	private var job: Job? = null
	private var rebuildJob: Job? = null

	/** Counts [rebuild] calls: a page whose cards were built across one is built again, so no card keeps the old style. */
	private var layoutVersion = 0

	/** Starts again with [request] (without startIndex and limit). */
	fun load(request: GetItemsRequest) = load(itemsLibrarySource(checkNotNull(api) { "No api to load items with" }, request))

	/** Starts again with the pages of [source]. */
	fun load(source: LibrarySource) {
		job?.cancel()
		rebuildJob?.cancel()
		this.source = source
		_state.update { LibraryPage(loading = true, generation = it.generation + 1) }
		fetch(source, startIndex = 0)
	}

	/**
	 * Loads the next page once [focusedIndex] comes within about 60 items of the end of what is loaded. After a failed
	 * page this tries it again, so the next step goes on instead of stopping for good.
	 */
	fun loadMoreIfNeeded(focusedIndex: Int) {
		val current = _state.value
		if (current.loading || current.fullyLoaded) return
		if (focusedIndex < current.entries.size - (pageSize / LOAD_AHEAD_DIVISOR).toInt()) return
		val source = source ?: return
		_state.update { it.copy(loading = true, error = null) }
		fetch(source, startIndex = current.entries.size)
	}

	/** Loads the page that failed again. */
	fun retry() {
		val source = source ?: return
		val current = _state.value
		if (current.loading) return
		_state.update { it.copy(loading = true, error = null) }
		fetch(source, startIndex = current.entries.size)
	}

	/** Replaces one item (after it changed on the server), or removes it when [item] is null. */
	fun replace(id: UUID, item: BaseItemDto?) {
		val current = _state.value
		val index = current.entries.indexOfFirst { it.id == id }
		if (index < 0) return
		val old = current.entries[index]
		val entries = current.entries.toMutableList()
		if (item == null) {
			entries.removeAt(index)
			_state.value = current.copy(entries = entries, total = (current.total - 1).coerceAtLeast(entries.size))
		} else {
			entries[index] = entryFactory.create(item, old.model.key)
			_state.value = current.copy(entries = entries)
		}
	}

	/**
	 * Builds every card again from the loaded items, with the same keys and without a new query (the card style
	 * changed). Cards that changed or arrived meanwhile were already built the new way and stay; a page that was being
	 * built while this was called is built once more before it is added.
	 */
	fun rebuild() {
		layoutVersion++
		val snapshot = _state.value
		if (snapshot.entries.isEmpty()) return
		rebuildJob?.cancel()
		rebuildJob = scope.launch {
			val rebuilt = withContext(workContext) {
				snapshot.entries.associate { entry -> entry.model.key to entryFactory.create(entry.item, entry.model.key) }
			}
			_state.update { current ->
				if (current.generation != snapshot.generation) current
				else current.copy(entries = current.entries.map { entry ->
					rebuilt[entry.model.key]?.takeIf { it.item === entry.item } ?: entry
				})
			}
		}
	}

	private fun fetch(source: LibrarySource, startIndex: Int) {
		val generation = _state.value.generation
		job = scope.launch {
			try {
				val response = source.page(startIndex, pageSize)
				val known = _state.value.entries.mapTo(HashSet()) { it.id }
				val items = response.items.filter { known.add(it.id) }
				// The snapshot of a rebuild meanwhile does not hold these cards yet: build them again with the new factory
				var added: List<LibraryEntry>
				do {
					val layout = layoutVersion
					added = withContext(workContext) { items.map { item -> entryFactory.create(item, item.id.toString()) } }
				} while (layout != layoutVersion)
				_state.update { current ->
					if (current.generation != generation) current
					else current.copy(
						entries = current.entries + added,
						// An empty page ends the list even if the server counted more (items removed meanwhile)
						total = if (response.items.isEmpty()) current.entries.size else response.total,
						loading = false,
						error = null,
					)
				}
			} catch (error: CancellationException) {
				throw error
			} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
				Timber.w(error, "Library page could not be loaded")
				_state.update { current ->
					if (current.generation != generation) current
					else current.copy(loading = false, error = error)
				}
			}
		}
	}

	companion object {
		const val PAGE_SIZE = 100

		/** The next page loads 100 / 1.7 ≈ 59 items before the end, as in the leanback grid. */
		private const val LOAD_AHEAD_DIVISOR = 1.7
	}
}
