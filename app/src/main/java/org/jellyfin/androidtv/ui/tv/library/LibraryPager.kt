package org.jellyfin.androidtv.ui.tv.library

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.tv.card.CardListStyle
import org.jellyfin.androidtv.ui.tv.card.CardModel
import org.jellyfin.androidtv.ui.tv.card.CardModelFactory
import org.jellyfin.androidtv.util.perf.JumpTrace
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
 * The pages of the running load that are built but not in the grid yet ([LibraryPager.pending]): their cards by the grid
 * index of their first card, for the query [generation]. The load adds them all at once when the last one came.
 */
class LibraryPendingPages(
	val generation: Int = 0,
	val pages: Map<Int, List<LibraryEntry>> = emptyMap(),
)

/**
 * Loads the items of a library grid page by page (100 at a time, like the leanback grid) and turns them into card
 * models off the main thread. Only one load runs at a time: a page, or the pages up to a jump of the letter bar, which
 * are asked for side by side ([loadThrough]). The answer of an outdated query is dropped. Items the server sends twice
 * (the order changed between two pages) are left out, so keys stay unique. A page that failed is tried again on the next
 * step near the end, as the leanback adapter did, or with [loadMore] on a step at the end.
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

	private val _pending = MutableStateFlow(LibraryPendingPages())

	/**
	 * The pages of the running load built so far, before they go into the grid: a jump of the letter bar loads the
	 * covers of where it lands from here, also when it only waits for a load that runs already.
	 */
	val pending: StateFlow<LibraryPendingPages> = _pending.asStateFlow()

	private var source: LibrarySource? = null
	private var job: Job? = null

	/** Where the next page on its way ends ([loadMore], [retry]); -1 while the running load is another one, or none runs. */
	private var nextPageEnd = -1
	private var rebuildJob: Job? = null

	/** Counts [rebuild] calls: a page whose cards were built across one is built again, so no card keeps the old style. */
	private var layoutVersion = 0

	/** The JumpTrace id of the running query, for the times of its first page. */
	private var queryTrace = 0

	/** Starts again with [request] (without startIndex and limit). */
	fun load(request: GetItemsRequest) = load(itemsLibrarySource(checkNotNull(api) { "No api to load items with" }, request))

	/** Starts again with the pages of [source]. */
	fun load(source: LibrarySource) {
		job?.cancel()
		rebuildJob?.cancel()
		this.source = source
		queryTrace = JumpTrace.query()
		_state.update { LibraryPage(loading = true, generation = it.generation + 1) }
		fetch(source, listOf(0 until pageSize), firstPage = true)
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
		fetch(source, listOf(current.entries.size until current.entries.size + pageSize), nextPage = true)
		return true
	}

	/**
	 * Loads pages until the card at [index] is there (the letter bar jumps to it). The missing items, up to [JUMP_PAGES]
	 * pages of them per round, are split into at most [JUMP_PARALLEL] requests that all go out at once (no second wave
	 * waits for a free slot) and go into the grid together and in order once all of them are there: one failed request
	 * leaves the grid as it was. With the cards the grid shows around the target ([window], see jumpWindow) the round
	 * that reaches it asks for exactly those in a small request of their own, first, so they come and show their covers
	 * early, and for the items before them in the other requests; nothing after the window. Without a window the items
	 * go up to whole pages in equal requests, the one with the card first, then the one before it. The grid can not show
	 * the target before the items in front of it are there (it holds one list without gaps), so the jump waits for all.
	 * Waits for a load that is running already, unless the card is there or the load is only the next page ([loadMore],
	 * also from the step onto a landed jump) that ends before the card: that one is dropped and its items are asked for
	 * with the jump's own, so a second jump right after the first does not wait a round trip for a page of 100 items
	 * with every field. Each request shows in [pending] as soon as it
	 * is built, so the covers around the card can load while the items before it still come. Returns the index to go to,
	 * at most the last card when the list ends before it, or null when the query changed meanwhile, a request failed or
	 * nothing is there. Its requests and the time it waits for a running load show in JumpTrace, for the latest jump.
	 */
	suspend fun loadThrough(index: Int, window: IntRange? = null): Int? {
		val generation = _state.value.generation
		val trace = JumpTrace.current()
		while (true) {
			val current = _state.value
			if (current.generation != generation) return null
			if (index < current.entries.size) return index
			val running = job
			if (current.loading && running != null && running.isActive) {
				if (nextPageEnd in 1..index) {
					JumpTrace.markFor(trace, JumpTrace.Event.DROP_RUNNING, current.entries.size)
					// No suspension until the jump's own load starts: the dropped page can not add its items any more
					running.cancel()
					nextPageEnd = -1
					_state.update { if (it.generation == generation) it.copy(loading = false) else it }
					continue
				}
				// Its requests are not this jump's (an untraced next page, or those of a jump this one replaced)
				JumpTrace.markFor(trace, JumpTrace.Event.WAIT_RUNNING, current.entries.size)
				running.join()
				JumpTrace.markFor(trace, JumpTrace.Event.WAIT_DONE, _state.value.entries.size)
				continue
			}
			if (current.fullyLoaded) return (current.entries.size - 1).takeIf { it >= 0 }
			val source = source ?: return null
			val start = current.entries.size
			val parts = window?.let { jumpParts(start, index, it, current.total) } ?: pageParts(start, index, current.total)
			_state.update { it.copy(loading = true, error = null) }
			fetch(source, parts, trace)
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
		fetch(source, listOf(current.entries.size until current.entries.size + pageSize), nextPage = true)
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

	/*
	 * A round of a jump without the grid's window: whole pages up to the card at [index], at most JUMP_PAGES of them and
	 * not beyond the end the server counted ([total]), in at most JUMP_PARALLEL equal requests (at least a page each: the
	 * first one may hold more than counted). The one with the card goes first, the one before it next.
	 */
	private fun pageParts(start: Int, index: Int, total: Int): List<IntRange> {
		val pages = ((index + 1 - start + pageSize - 1) / pageSize).coerceIn(1, JUMP_PAGES)
		val span = (pages * pageSize).let { if (total < 0) it else it.coerceAtMost(total - start) }
		val limit = maxOf(pageSize, (span + JUMP_PARALLEL - 1) / JUMP_PARALLEL)
		val starts = List((span + limit - 1) / limit) { start + it * limit }
		return starts.sortedBy { first ->
			when (index - first) {
				in 0 until limit -> 0
				in limit until 2 * limit -> 1
				else -> 2
			}
		}.map { it until it + limit }
	}

	/*
	 * A round of a jump with the cards the grid shows around the target ([window]): when they are within JUMP_PAGES
	 * pages, a small request for exactly them (from the loaded end at the most, through the card at [index] at the
	 * least, not beyond the end the server counted) goes first, and the items before it come in up to JUMP_PARALLEL - 1
	 * equal requests of at least MIN_JUMP_REQUEST, the nearest first. Further away the round loads whole pages
	 * ([pageParts]) and the next one comes closer.
	 */
	private fun jumpParts(start: Int, index: Int, window: IntRange, total: Int): List<IntRange>? {
		val first = window.first.coerceIn(start, index)
		var end = maxOf(window.last + 1, index + 1)
		if (total >= 0) end = end.coerceAtMost(total)
		if (end <= first) return null
		val gap = first - start
		if (gap > JUMP_PAGES * pageSize) return null
		val count = minOf(JUMP_PARALLEL - 1, (gap + MIN_JUMP_REQUEST - 1) / MIN_JUMP_REQUEST)
		val rest = List(count) { part -> start + gap * part / count until start + gap * (part + 1) / count }
		return listOf(first until end) + rest.asReversed()
	}

	/**
	 * Loads the items of [parts] (index ranges that follow each other without a gap) side by side, at most
	 * [JUMP_PARALLEL] at once, asked for in the order given, and adds them in order once every one is there; a failed
	 * request adds none of them. Cards are built off the main thread as each request comes and show in [pending] until
	 * they go into the grid. The requests of a jump of the letter bar (with its JumpTrace id [trace]) show their times
	 * there while it is the latest jump, those of the [firstPage] of a query in its load times. A [nextPage] may be dropped
	 * by a jump that needs more ([loadThrough]).
	 */
	private fun fetch(
		source: LibrarySource,
		parts: List<IntRange>,
		trace: Int? = null,
		nextPage: Boolean = false,
		firstPage: Boolean = false,
	) {
		val generation = _state.value.generation
		_pending.value = LibraryPendingPages(generation)
		nextPageEnd = if (nextPage) parts.last().last + 1 else -1
		job = scope.launch {
			try {
				val pages = coroutineScope {
					val gate = Semaphore(JUMP_PARALLEL)
					val loads = HashMap<Int, Deferred<Pair<LibrarySourcePage, List<LibraryEntry>>>>()
					for (part in parts) {
						val start = part.first
						loads[start] = async {
							val response = gate.withPermit { page(source, start, part.last + 1 - start, trace, firstPage) }
							val built = build(response.items)
							_pending.update { pending ->
								if (pending.generation != generation || _state.value.generation != generation) pending
								else LibraryPendingPages(generation, pending.pages + (start to built))
							}
							response to built
						}
					}
					parts.map { it.first }.sorted().map { loads.getValue(it).await() }
				}
				_state.update { current ->
					if (current.generation != generation) return@update current
					// A first page merged meanwhile may already hold some of these items, a page may repeat one of the page before
					val present = current.entries.mapTo(HashSet()) { it.id }
					val added = ArrayList<LibraryEntry>()
					var total = current.total
					for ((response, built) in pages) {
						// An empty page ends the list even if the server counted more (items removed meanwhile)
						if (response.items.isEmpty()) {
							total = current.entries.size + added.size
							break
						}
						built.filterTo(added) { present.add(it.id) }
						total = response.total
					}
					current.copy(entries = current.entries + added, total = total, loading = false, error = null)
				}
				dropPending(generation)
			} catch (error: CancellationException) {
				throw error
			} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
				Timber.w(error, "Library page could not be loaded")
				_state.update { current ->
					if (current.generation != generation) current
					else current.copy(loading = false, error = error)
				}
				dropPending(generation)
			}
		}
	}

	// One request; those of a jump of the letter bar ([trace]) and the first page of a query show their times in JumpTrace
	private suspend fun page(source: LibrarySource, start: Int, limit: Int, trace: Int?, firstPage: Boolean = false): LibrarySourcePage {
		if (trace == null && !firstPage) return source.page(start, limit)
		val query = queryTrace
		fun ended(items: Int) {
			if (trace != null) JumpTrace.markFor(trace, JumpTrace.Event.REQUEST_END, start, items)
			if (firstPage) JumpTrace.load(query, JumpTrace.LoadEvent.FIRST_PAGE_END, items)
		}
		if (trace != null) JumpTrace.markFor(trace, JumpTrace.Event.REQUEST_START, start, limit)
		if (firstPage) JumpTrace.load(query, JumpTrace.LoadEvent.FIRST_PAGE_START, limit)
		val response = try {
			source.page(start, limit)
		} catch (error: CancellationException) {
			throw error
		} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
			ended(-1)
			throw error
		}
		ended(response.items.size)
		return response
	}

	// The pages of the load of [generation] went into the grid or failed: nothing of it is on its way any more
	private fun dropPending(generation: Int) {
		_pending.update { if (it.generation == generation && it.pages.isNotEmpty()) LibraryPendingPages(generation) else it }
	}

	/** Cards for [items] off the main thread; built again when a [rebuild] came meanwhile, so none keeps the old style. */
	private suspend fun build(items: List<BaseItemDto>): List<LibraryEntry> {
		var built: List<LibraryEntry>
		do {
			val layout = layoutVersion
			built = withContext(workContext) { items.map { item -> entryFactory.create(item, item.id.toString()) } }
		} while (layout != layoutVersion)
		return built
	}

	companion object {
		const val PAGE_SIZE = 100

		/** The most pages' worth of items one round of [loadThrough] asks for, so a far jump does not load thousands at once. */
		const val JUMP_PAGES = 8

		/**
		 * Requests of [loadThrough] on their way at the same time: faster than one after the other, without flooding the
		 * server, and below the five requests per host OkHttp runs at once, which covers share with the pages.
		 */
		const val JUMP_PARALLEL = 4

		/**
		 * The smallest request for the items before the window of a jump: smaller ones would hardly come back faster, the
		 * server runs the whole query for each.
		 */
		private const val MIN_JUMP_REQUEST = 25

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
