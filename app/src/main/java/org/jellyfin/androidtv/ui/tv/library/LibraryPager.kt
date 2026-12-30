package org.jellyfin.androidtv.ui.tv.library

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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

	/**
	 * The card of an item far from the screen (background loading, rebuild): without decoding its cover's BlurHash
	 * placeholder ahead, so thousands of them neither cost the time nor push the placeholders of the shown cards out of
	 * their cache. The card decodes it once it is shown. The same as [create] for a factory that decodes nothing.
	 */
	fun createAhead(item: BaseItemDto, key: String): LibraryEntry = create(item, key)
}

/** Grid cards from [factory] in [style] (static height, as the leanback grid). */
fun cardLibraryEntryFactory(factory: CardModelFactory, style: CardListStyle) = object : LibraryEntryFactory {
	override fun create(item: BaseItemDto, key: String) = entry(item, key, decodePlaceholder = true)

	override fun createAhead(item: BaseItemDto, key: String) = entry(item, key, decodePlaceholder = false)

	private fun entry(item: BaseItemDto, key: String, decodePlaceholder: Boolean): LibraryEntry {
		val row = BaseItemDtoBaseRowItem(item, staticHeight = true)
		return LibraryEntry(item, row, factory.create(row, style, key, decodePlaceholder))
	}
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
	/** The cards are the first ones from the last visit, until the server answered ([LibraryPager.load]). */
	val stored: Boolean = false,
) {
	val fullyLoaded: Boolean get() = total >= 0 && entries.size >= total

	/** How many titles of the running query are there: the [stored] cards are none of them. */
	val loaded: Int get() = if (stored) 0 else entries.size
}

/**
 * The pages of the running load that are built but not in the grid yet ([LibraryPager.pending]): their cards by the grid
 * index of their first card, for the query [generation]. The load adds them all at once when the last one came.
 */
class LibraryPendingPages(
	val generation: Int = 0,
	val pages: Map<Int, List<LibraryEntry>> = emptyMap(),
)

/** One request of the background loading of a library grid: the items [range] of the query, fetched and built. */
private class AheadRequest(val range: IntRange, val answer: Deferred<BuiltPage?>)

/** The answer to one request with its cards, built for the card layout [layout] (LibraryPager.rebuild counts it). */
private class BuiltPage(val response: LibrarySourcePage, val entries: List<LibraryEntry>, val layout: Int)

/**
 * Loads the items of a library grid page by page (100 at a time, like the leanback grid) and turns them into card
 * models off the main thread. Only one load runs at a time: a page, or the pages up to a jump of the letter bar, which
 * are asked for side by side ([loadThrough]). Besides it the rest of the query may load in the background
 * ([loadInBackground]); a load that needs items the background asks for already waits for its requests instead of
 * asking again. The answer of an outdated query is dropped. Items the server sends twice (the order changed between two
 * pages) are left out, so keys stay unique. A page that failed is tried again on the next step near the end, as the
 * leanback adapter did, or with [loadMore] on a step at the end.
 */
class LibraryPager(
	private val entryFactory: LibraryEntryFactory,
	private val scope: CoroutineScope,
	private val pageSize: Int = PAGE_SIZE,
	/** Where the cards are built (Dispatchers.Default; tests pass their own). */
	private val workContext: CoroutineContext = Dispatchers.Default,
	/** The most items one request of the background loading asks for ([loadInBackground]). */
	private val backgroundRequest: Int = pageSize * BACKGROUND_PAGES,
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

	/**
	 * The requests of the background loading on their way, or answered and not in the grid yet, in order: a load that
	 * needs their items waits for them ([borrow]) instead of asking again. Only touched on the main thread.
	 */
	private var ahead: List<AheadRequest> = emptyList()
	private var backgroundJob: Job? = null

	/** Starts again with [request] (without startIndex and limit). */
	fun load(request: GetItemsRequest) = load(itemsLibrarySource(checkNotNull(api) { "No api to load items with" }, request))

	/** Starts again with the pages of [source], from an empty grid. */
	fun load(source: LibrarySource) = load(stored = null, source)

	/**
	 * Starts again with the pages of [source]; the background loading of the query before stops. What [stored] knows from
	 * the last visit shows until the first page is there, which takes its place.
	 */
	fun load(stored: (suspend () -> List<BaseItemDto>?)?, source: LibrarySource) {
		job?.cancel()
		rebuildJob?.cancel()
		backgroundJob?.cancel()
		ahead = emptyList()
		this.source = source
		_state.update { LibraryPage(loading = true, generation = it.generation + 1) }
		fetch(source, listOf(0 until pageSize))
		if (stored != null) showStored(_state.value.generation, stored)
	}

	private fun showStored(generation: Int, stored: suspend () -> List<BaseItemDto>?) {
		scope.launch {
			val items = stored()
			if (items.isNullOrEmpty() || _state.value.generation != generation) return@launch
			val built = build(items)
			_state.update { current ->
				// The server was faster
				if (current.generation != generation || current.total >= 0) current
				else current.copy(entries = built, stored = true)
			}
		}
	}

	/** The answers of the server in the place of the stored cards; one that did not change stays as it is. */
	private fun LibraryPage.withoutStored(pages: List<Pair<LibrarySourcePage, List<LibraryEntry>>>): LibraryPage {
		val known = entries.associateBy { it.id }
		val fresh = pages.map { (response, built) ->
			response to built.map { entry -> known[entry.id]?.takeIf { it.item == entry.item } ?: entry }
		}
		return copy(entries = emptyList(), stored = false).withPages(fresh, start = 0)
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
		fetchPage(source, current.loaded)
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
	 * with every field. Requests of the background loading ([loadInBackground]) on their way for the next items are not
	 * asked for again: the jump waits for those up to the card and asks for the rest beside them at once. Each request
	 * shows in [pending] as soon as it is built, so the covers around the card can load while the items before it still
	 * come. Returns the index to go to,
	 * at most the last card when the list ends before it, or null when the query changed meanwhile, a request failed or
	 * nothing is there.
	 */
	suspend fun loadThrough(index: Int, window: IntRange? = null): Int? {
		val generation = _state.value.generation
		while (true) {
			val current = _state.value
			if (current.generation != generation) return null
			if (index < current.loaded) return index
			val running = job
			if (current.loading && running != null && running.isActive) {
				if (nextPageEnd in 1..index) {
					// No suspension until the jump's own load starts: the dropped page can not add its items any more
					running.cancel()
					nextPageEnd = -1
					_state.update { if (it.generation == generation) it.copy(loading = false) else it }
					continue
				}
				running.join()
				continue
			}
			if (current.fullyLoaded) return (current.entries.size - 1).takeIf { it >= 0 }
			val source = source ?: return null
			val start = current.loaded
			// The background loading may ask for the next items already: its requests are used, the rest is asked for
			val borrowed = aheadFrom(start)
			val covered = borrowed.lastOrNull()?.let { it.range.last + 1 } ?: start
			_state.update { it.copy(loading = true, error = null) }
			if (index < covered) {
				fetch(source, emptyList(), borrowed = borrowed.filter { it.range.first <= index })
			} else {
				// Beside the background requests still on their way, so together they stay within JUMP_PARALLEL
				val parallel = (JUMP_PARALLEL - borrowed.count { !it.answer.isCompleted }).coerceAtLeast(1)
				val parts = window?.let { jumpParts(covered, index, it, current.total, parallel) }
					?: pageParts(covered, index, current.total, parallel)
				fetch(source, parts, borrowed = borrowed)
			}
			job?.join()
			val after = _state.value
			if (after.generation != generation || after.error != null) return null
			// Only items it had already: the server holds fewer than it counted, go to what is there
			if (after.loaded == current.loaded) return index.coerceAtMost(after.entries.size - 1).takeIf { it >= 0 }
		}
	}

	/** Loads the page that failed again. */
	fun retry() {
		val source = source ?: return
		val current = _state.value
		if (current.loading) return
		_state.update { it.copy(loading = true, error = null) }
		fetchPage(source, current.loaded)
	}

	// The next page from [start], with the requests of the background loading on their way for it
	private fun fetchPage(source: LibrarySource, start: Int) {
		val end = start + pageSize
		val borrowed = aheadFrom(start).takeWhile { it.range.first < end }
		val from = borrowed.lastOrNull()?.let { it.range.last + 1 } ?: start
		fetch(source, if (from < end) listOf(from until end) else emptyList(), nextPage = true, borrowed = borrowed)
	}

	/**
	 * Loads the first page of the running query again and merges it by id into the loaded cards, as the leanback grid
	 * did when the user came back to it: a card whose item is still there keeps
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
		val total = response.total.coerceAtLeast(items.size)
		// Up to the whole library (background loading): the merged list is made off the main thread from what the grid
		// holds, and the grid only gets it while nothing changed meanwhile; otherwise it is made again from the new state
		repeat(REFRESH_MERGE_TRIES) {
			val layout = layoutVersion
			val current = _state.value
			if (current.generation != snapshot.generation) return null
			val next = withContext(workContext) { current.withFirstPage(items, ended, total) }
			if (layout != layoutVersion) return@repeat
			var merged = false
			_state.update { now -> if (now === current) next.also { merged = true } else now }
			if (merged) return seen
		}
		// The grid kept changing under it: merged where it is, the cards of the first page built once more off the main thread
		var fresh: List<LibraryEntry>
		do {
			val layout = layoutVersion
			val loaded = _state.value.entries
			fresh = withContext(workContext) { freshFirstPage(loaded, items) }
		} while (layout != layoutVersion)
		var merged = false
		_state.update { current ->
			if (current.generation != snapshot.generation) return@update current
			merged = true
			val entries = mergeLibraryFirstPage(current.entries, fresh, ended)
			current.copy(entries = entries, total = if (ended) entries.size else total)
		}
		return if (merged) seen else null
	}

	/**
	 * Asks again for a page around [index] and takes over what changed, by id; order and number stay. Returns the cards from
	 * there the answer lacks, null without an answer.
	 */
	suspend fun refreshAround(index: Int): List<UUID>? {
		val source = source ?: return emptyList()
		val snapshot = _state.value
		if (snapshot.entries.isEmpty()) return emptyList()
		val start = (index - pageSize / 2).coerceAtLeast(0)
		val items = try {
			source.page(start, pageSize).items
		} catch (error: CancellationException) {
			throw error
		} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
			Timber.w(error, "Library page could not be loaded again")
			return null
		}
		if (_state.value.generation != snapshot.generation) return emptyList()
		val known = _state.value.entries.associateBy { it.id }
		for (item in items) if (known[item.id]?.let { it.item != item } == true) replace(item.id, item)
		val answered = items.mapTo(HashSet()) { it.id }
		return snapshot.entries.drop(start).take(pageSize).map { it.id }.filterNot { it in answered }
	}

	// [this] with the first page loaded again ([items], [ended] the query with it, the server counts [total])
	private fun LibraryPage.withFirstPage(items: List<BaseItemDto>, ended: Boolean, total: Int): LibraryPage {
		val merged = mergeLibraryFirstPage(entries, freshFirstPage(entries, items), ended)
		return copy(entries = merged, total = if (ended) merged.size else total)
	}

	/*
	 * The cards of the first page loaded again: a card of [loaded] whose item did not change stays as it is, a changed
	 * one is built anew with its key, a new item gets a card of its own.
	 */
	private fun freshFirstPage(loaded: List<LibraryEntry>, items: List<BaseItemDto>): List<LibraryEntry> {
		val known = loaded.associateBy { it.id }
		return items.map { item ->
			val old = known[item.id]
			when {
				old == null -> entryFactory.create(item, item.id.toString())
				old.item == item -> old
				else -> entryFactory.create(item, old.model.key)
			}
		}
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
			// Without an answer of the server yet the number of titles stays unknown
			val total = if (current.total < 0) current.total else (current.total - 1).coerceAtLeast(entries.size)
			_state.value = current.copy(entries = entries, total = total)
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
				snapshot.entries.associate { entry -> entry.model.key to entryFactory.createAhead(entry.item, entry.model.key) }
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
	 * not beyond the end the server counted ([total]), in at most [parallel] equal requests (at least a page each: the
	 * first one may hold more than counted). The one with the card goes first, the one before it next.
	 */
	private fun pageParts(start: Int, index: Int, total: Int, parallel: Int = JUMP_PARALLEL): List<IntRange> {
		val pages = ((index + 1 - start + pageSize - 1) / pageSize).coerceIn(1, JUMP_PAGES)
		val span = (pages * pageSize).let { if (total < 0) it else it.coerceAtMost(total - start) }
		val limit = maxOf(pageSize, (span + parallel - 1) / parallel)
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
	 * least, not beyond the end the server counted) goes first, and the items before it come in up to [parallel] - 1 (at
	 * least one) equal requests of at least MIN_JUMP_REQUEST, the nearest first. Further away the round loads whole pages
	 * ([pageParts]) and the next one comes closer.
	 */
	private fun jumpParts(start: Int, index: Int, window: IntRange, total: Int, parallel: Int = JUMP_PARALLEL): List<IntRange>? {
		val first = window.first.coerceIn(start, index)
		var end = maxOf(window.last + 1, index + 1)
		if (total >= 0) end = end.coerceAtMost(total)
		if (end <= first) return null
		val gap = first - start
		if (gap > JUMP_PAGES * pageSize) return null
		val count = minOf((parallel - 1).coerceAtLeast(1), (gap + MIN_JUMP_REQUEST - 1) / MIN_JUMP_REQUEST)
		val rest = List(count) { part -> start + gap * part / count until start + gap * (part + 1) / count }
		return listOf(first until end) + rest.asReversed()
	}

	/**
	 * Loads the rest of the query in the background, up to [limit] titles, so a jump of the letter bar later only
	 * scrolls: in rounds of up to [BACKGROUND_PARALLEL] big requests of at most [backgroundRequest] items side by side,
	 * each once no other load runs and [gate] lets it go on (the screen is shown). The cards are built off the main thread
	 * and the items of a round go into the grid in one step at its end, added after the loaded ones; covers are not
	 * loaded ahead. A page or jump that needs items a round asks for waits for its requests instead of asking again
	 * ([aheadFrom]). Stops with a new query ([load]), at the end or at the limit, and quietly after a failed request: no
	 * error shows, the grid loads its pages on the way as before.
	 */
	fun loadInBackground(limit: Int, gate: suspend () -> Unit = {}) {
		backgroundJob?.cancel()
		val source = source ?: return
		val generation = _state.value.generation
		backgroundJob = scope.launch {
			while (true) {
				gate()
				// Not beside another load: that one asks for what the grid needs now
				val now = _state.first { it.generation != generation || (!it.loading && it.error == null && it.total >= 0) }
				if (now.generation != generation) return@launch
				val start = now.entries.size
				val end = minOf(now.total, limit)
				if (start >= end) return@launch
				// No suspension from the check above until the requests are known to the loads that may borrow them
				val requests = backgroundParts(start, end).map { part ->
					AheadRequest(part, async { backgroundPage(source, part) })
				}
				ahead = requests
				// Known to the loads until its items are in the grid
				val (answered, added) = try {
					// The answers up to the first failure go in; after one the background loading ends without a word
					val answers = requests.map { it.answer.await() }
					val answered = requests.zip(answers).takeWhile { (_, answer) -> answer != null }.map { (request, answer) ->
						request.range to checkNotNull(answer)
					}
					answered to addInBackground(generation, answered)
				} finally {
					if (ahead === requests) ahead = emptyList()
				}
				if (answered.size < requests.size) return@launch
				// Only items it had already: the server holds fewer than it counts, nothing more to come
				if (added == 0) return@launch
			}
		}
	}

	/*
	 * The requests of a background round from [start] up to [end]: up to BACKGROUND_PARALLEL of at most
	 * [backgroundRequest] items, the rest in equal parts.
	 */
	private fun backgroundParts(start: Int, end: Int): List<IntRange> {
		val remaining = end - start
		val count = minOf(BACKGROUND_PARALLEL, (remaining + backgroundRequest - 1) / backgroundRequest)
		val size = minOf(backgroundRequest, (remaining + count - 1) / count)
		return List(count) { part -> start + part * size until minOf(end, start + (part + 1) * size) }.filterNot { it.isEmpty() }
	}

	// One request of the background loading with its cards, null when it failed (it never fails the loading's job)
	private suspend fun backgroundPage(source: LibrarySource, part: IntRange): BuiltPage? {
		val start = part.first
		val limit = part.last + 1 - start
		return try {
			val response = source.page(start, limit)
			// Data only: their placeholders are decoded once their cards come near the screen
			val entries = build(response.items, ahead = true)
			BuiltPage(response, entries, layoutVersion)
		} catch (error: CancellationException) {
			throw error
		} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
			Timber.w(error, "Library items could not be loaded in the background")
			null
		}
	}

	/*
	 * The answers of a background round into the grid of [generation], from where the grid ends now: a load that took
	 * some of them already (it borrowed them) added those, a first page merged meanwhile or a removed card moved the end
	 * off their boundaries, then the round adds nothing and the next one goes on from the end. The new list is made off
	 * the main thread; the grid only gets it, as long as nothing changed meanwhile. Returns the number of cards added, -1
	 * when the round went nowhere because the grid changed.
	 */
	private suspend fun addInBackground(generation: Int, answered: List<Pair<IntRange, BuiltPage>>): Int {
		repeat(BACKGROUND_ADD_TRIES) {
			val snapshot = _state.value
			if (snapshot.generation != generation) return -1
			val from = answered.indexOfFirst { (range, _) -> range.first == snapshot.entries.size }
			if (from < 0) return -1
			val pages = answered.drop(from).map { (_, page) -> page.response to cardsOf(page) }
			val next = withContext(workContext) { snapshot.withPages(pages, snapshot.entries.size) }
			var added = false
			_state.update { current -> if (current === snapshot) next.also { added = true } else current }
			if (added) return next.entries.size - snapshot.entries.size
		}
		return -1
	}

	// The cards of [page] in the current card layout: built once more when a rebuild came after they were built
	private suspend fun cardsOf(page: BuiltPage): List<LibraryEntry> =
		if (page.layout == layoutVersion) page.entries else build(page.response.items, ahead = true)

	/*
	 * The requests of the background loading for the items from [start] on, as long as they follow each other without a
	 * gap: what a load from there can wait for instead of asking. Requests that end before [start] are skipped: a page or
	 * jump took them already and put their items into the grid, while the rest of their round is still on its way.
	 */
	private fun aheadFrom(start: Int): List<AheadRequest> {
		val chain = ArrayList<AheadRequest>()
		var next = start
		for (request in ahead) {
			if (request.range.last < next) continue
			if (request.range.first != next) break
			chain += request
			next = request.range.last + 1
		}
		return chain
	}

	/*
	 * The answer of a request of the background loading for a load (a page or a jump); when it failed, or the background
	 * loading stopped while this load goes on, the load asks for its items itself.
	 */
	private suspend fun borrow(source: LibrarySource, request: AheadRequest): Pair<LibrarySourcePage, List<LibraryEntry>> {
		val start = request.range.first
		val answer = try {
			request.answer.await()
		} catch (error: CancellationException) {
			// Only the background loading was cancelled, unless this load was too
			currentCoroutineContext().ensureActive()
			null
		}
		if (answer != null) return answer.response to cardsOf(answer)
		val response = source.page(start, request.range.last + 1 - start)
		return response to build(response.items)
	}

	/**
	 * Loads the items of [parts] (index ranges that follow each other without a gap) side by side, at most
	 * [JUMP_PARALLEL] at once, asked for in the order given, and adds them in order once every one is there; a failed
	 * request adds none of them. Requests of the background loading for the items before them ([borrowed]) are waited for
	 * instead of asked for. Cards are built off the main thread as each request comes and show in [pending] until they go
	 * into the grid. A [nextPage] may be dropped by a jump that needs more ([loadThrough]).
	 */
	private fun fetch(
		source: LibrarySource,
		parts: List<IntRange>,
		nextPage: Boolean = false,
		borrowed: List<AheadRequest> = emptyList(),
	) {
		val generation = _state.value.generation
		val start = _state.value.loaded
		_pending.value = LibraryPendingPages(generation)
		val ranges = borrowed.map { it.range } + parts
		nextPageEnd = if (nextPage && ranges.isNotEmpty()) ranges.maxOf { it.last } + 1 else -1
		job = scope.launch {
			try {
				val pages = coroutineScope {
					val gate = Semaphore(JUMP_PARALLEL)
					val loads = HashMap<Int, Deferred<Pair<LibrarySourcePage, List<LibraryEntry>>>>()
					fun shown(start: Int, page: Pair<LibrarySourcePage, List<LibraryEntry>>) = page.also { (_, built) ->
						_pending.update { pending ->
							if (pending.generation != generation || _state.value.generation != generation) pending
							else LibraryPendingPages(generation, pending.pages + (start to built))
						}
					}
					for (request in borrowed) {
						loads[request.range.first] = async { shown(request.range.first, borrow(source, request)) }
					}
					for (part in parts) {
						val start = part.first
						loads[start] = async {
							val response = gate.withPermit { source.page(start, part.last + 1 - start) }
							shown(start, response to build(response.items))
						}
					}
					loads.keys.sorted().map { loads.getValue(it).await() }
				}
				// A card left the grid meanwhile (watched under "unwatched"): the answer may begin one item too late
				var moved = false
				_state.update { current ->
					moved = current.generation == generation && current.entries.size < start
					when {
						current.generation != generation -> current
						current.stored -> current.withoutStored(pages).copy(loading = false, error = null)
						moved -> current.copy(loading = false)
						else -> current.withPages(pages, start).copy(loading = false, error = null)
					}
				}
				dropPending(generation)
				if (moved) loadMore()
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

	// The pages of the load of [generation] went into the grid or failed: nothing of it is on its way any more
	private fun dropPending(generation: Int) {
		_pending.update { if (it.generation == generation && it.pages.isNotEmpty()) LibraryPendingPages(generation) else it }
	}

	/**
	 * Cards for [items] off the main thread; built again when a [rebuild] came meanwhile, so none keeps the old style.
	 * Cards [ahead] of the screen (background loading) are built without their placeholders (LibraryEntryFactory.createAhead).
	 */
	private suspend fun build(items: List<BaseItemDto>, ahead: Boolean = false): List<LibraryEntry> {
		var built: List<LibraryEntry>
		do {
			val layout = layoutVersion
			built = withContext(workContext) {
				items.map { item ->
					val key = item.id.toString()
					if (ahead) entryFactory.createAhead(item, key) else entryFactory.create(item, key)
				}
			}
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

		/**
		 * The most titles of a query that load in the background ([loadInBackground]): a film or show library is there
		 * whole, a big music library loads its pages on the way, its card models stay within a few megabytes.
		 */
		const val BACKGROUND_LIMIT = 3_000

		/** Requests of a background round on their way side by side: quick, while the covers keep most connections. */
		const val BACKGROUND_PARALLEL = 2

		/** Pages' worth of items one request of the background loading asks for at the most (400 with pages of 100). */
		const val BACKGROUND_PAGES = 4

		// Tries to add a background round while the grid changes under it, before it leaves it to the next round
		private const val BACKGROUND_ADD_TRIES = 3

		// Tries to merge a first page loaded again off the main thread while the grid changes, before it merges on it
		private const val REFRESH_MERGE_TRIES = 3
	}
}

/*
 * [this] with the answers of following requests ([pages], in order) added at the end, without items it holds already (a
 * first page merged meanwhile may hold some, a page may repeat one of the page before), and the total of the last one.
 * An empty page ends the list even if the server counted more (items removed meanwhile), and so does an answer from [start]
 * to the end without a new item: an item sent twice counts once, else the end would be asked for again and again.
 */
private fun LibraryPage.withPages(pages: List<Pair<LibrarySourcePage, List<LibraryEntry>>>, start: Int): LibraryPage {
	val present = entries.mapTo(HashSet()) { it.id }
	val added = ArrayList<LibraryEntry>()
	var total = total
	for ((response, built) in pages) {
		if (response.items.isEmpty()) {
			total = entries.size + added.size
			break
		}
		built.filterTo(added) { present.add(it.id) }
		total = response.total
	}
	if (added.isEmpty() && start + pages.sumOf { (response, _) -> response.items.size } >= total) total = entries.size
	return copy(entries = entries + added, total = total)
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
