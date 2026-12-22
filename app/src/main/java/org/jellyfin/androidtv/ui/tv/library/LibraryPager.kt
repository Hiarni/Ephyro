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
 * tried again on the next step near the end, as the leanback adapter did, or with [loadMore] on a step at the end.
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
		loadMore()
	}

	/**
	 * Loads the next page now, also after it failed (a step towards the end at the last loaded line, where the focus
	 * can not move on and [loadMoreIfNeeded] is never called). Returns true while a page is on its way, false when
	 * every item is there or nothing is loaded yet.
	 */
	fun loadMore(): Boolean {
		val current = _state.value
		if (current.loading) return true
		if (current.fullyLoaded) return false
		val source = source ?: return false
		_state.update { it.copy(loading = true, error = null) }
		fetch(source, startIndex = current.entries.size)
		return true
	}

	/**
	 * Loads pages until the card at [index] is there (the letter bar jumps to it), up to [JUMP_PAGES] pages at a time;
	 * waits for a page that is loading already. Returns the index to go to, at most the last card when the list ends
	 * before it, or null when the query changed meanwhile, a page failed or nothing is there.
	 */
	suspend fun loadThrough(index: Int): Int? {
		val generation = _state.value.generation
		while (true) {
			job?.join()
			val current = _state.value
			if (current.generation != generation) return null
			if (index < current.entries.size || current.fullyLoaded) {
				return index.coerceAtMost(current.entries.size - 1).takeIf { it >= 0 }
			}
			val source = source ?: return null
			val pages = ((index + 1 - current.entries.size + pageSize - 1) / pageSize).coerceIn(1, JUMP_PAGES)
			_state.update { it.copy(loading = true, error = null) }
			fetch(source, startIndex = current.entries.size, limit = pages * pageSize)
			job?.join()
			val after = _state.value
			if (after.generation != generation || after.error != null) return null
			// Only items it had already: the server holds fewer than it counted, go to what is there
			if (after.entries.size == current.entries.size) return index.coerceAtMost(after.entries.size - 1).takeIf { it >= 0 }
		}
	}

	/** Loads the page that failed again. */
	fun retry() {
		val source = source ?: return
		val current = _state.value
		if (current.loading) return
		_state.update { it.copy(loading = true, error = null) }
		fetch(source, startIndex = current.entries.size)
	}

	/**
	 * Loads the first page of the running query again and merges it by id into the loaded cards, as the leanback grid
	 * did when the user came back to it (ItemRowAdapter.Retrieve and setItems): a card whose item is still there keeps
	 * its key (and its entry when the item did not change), cards of the first page that are no longer on it leave, new
	 * items come in at their place and the total is taken over. Later pages stay as they are. Nothing shows while it
	 * loads and a failure keeps the grid as it is. Returns the ids of the first page, or null when nothing was merged
	 * (nothing loaded yet, a new query meanwhile, an error).
	 */
	suspend fun refreshFirstPage(): Set<UUID>? {
		val source = source ?: return null
		val snapshot = _state.value
		if (snapshot.entries.isEmpty()) return null
		val response = try {
			source.page(0, pageSize)
		} catch (error: CancellationException) {
			throw error
		} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
			Timber.w(error, "Library first page could not be loaded again")
			return null
		}
		val seen = HashSet<UUID>()
		val items = response.items.filter { seen.add(it.id) }
		// What the server sent decides the end, not what is left of it: an item sent twice does not make the page short
		val ended = response.items.size < pageSize
		var fresh: List<LibraryEntry>
		do {
			val layout = layoutVersion
			val known = _state.value.entries.associateBy { it.id }
			fresh = withContext(workContext) {
				items.map { item ->
					val old = known[item.id]
					when {
						old == null -> entryFactory.create(item, item.id.toString())
						old.item == item -> old
						else -> entryFactory.create(item, old.model.key)
					}
				}
			}
		} while (layout != layoutVersion)
		var merged = false
		_state.update { current ->
			if (current.generation != snapshot.generation) return@update current
			merged = true
			val entries = mergeLibraryFirstPage(current.entries, fresh, ended)
			current.copy(
				entries = entries,
				total = if (ended) entries.size else response.total.coerceAtLeast(items.size),
			)
		}
		return if (merged) seen else null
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

	private fun fetch(source: LibrarySource, startIndex: Int, limit: Int = pageSize) {
		val generation = _state.value.generation
		job = scope.launch {
			try {
				val response = source.page(startIndex, limit)
				val known = _state.value.entries.mapTo(HashSet()) { it.id }
				val items = response.items.filter { known.add(it.id) }
				// The snapshot of a rebuild meanwhile does not hold these cards yet: build them again with the new factory
				var added: List<LibraryEntry>
				do {
					val layout = layoutVersion
					added = withContext(workContext) { items.map { item -> entryFactory.create(item, item.id.toString()) } }
				} while (layout != layoutVersion)
				_state.update { current ->
					if (current.generation != generation) return@update current
					// A first page merged meanwhile may already hold some of these items
					val present = current.entries.mapTo(HashSet()) { it.id }
					current.copy(
						entries = current.entries + added.filter { present.add(it.id) },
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

		/** The most pages one request of [loadThrough] asks for, so a far jump does not load thousands of items at once. */
		const val JUMP_PAGES = 5

		/** The next page loads 100 / 1.7 ≈ 59 items before the end, as in the leanback grid. */
		private const val LOAD_AHEAD_DIVISOR = 1.7
	}
}

/**
 * The loaded cards [entries] with the first page loaded again ([fresh], without items the server sent twice): the fresh page
 * first, then the loaded cards that are not on it and came after the boundary card. The boundary is the last card of the
 * fresh page that was loaded before, i.e. where the first page ends now. Cards before it which are missing on the fresh
 * page left the query (changed, filtered out, deleted); cards after it were pushed on by new items and stay. A card that
 * moved up from a later page (played again under "last played") is only taken out at its old place, so the cards
 * between the first page and that place stay in order. When the query [ended] with it (the server sent fewer items
 * than asked for) nothing comes after the fresh page.
 */
fun mergeLibraryFirstPage(entries: List<LibraryEntry>, fresh: List<LibraryEntry>, ended: Boolean): List<LibraryEntry> {
	if (ended) return fresh
	val ids = fresh.mapTo(HashSet()) { it.id }
	val oldIndex = entries.withIndex().associate { (index, entry) -> entry.id to index }
	val boundary = fresh.asReversed().firstNotNullOfOrNull { oldIndex[it.id] } ?: -1
	return fresh + entries.drop(boundary + 1).filter { ids.add(it.id) }
}
