package org.jellyfin.androidtv.ui.tv.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.ui.browsing.SortOption
import org.jellyfin.androidtv.ui.itemhandling.LaunchContext
import org.jellyfin.androidtv.ui.tv.focus.AnchorKeys
import org.jellyfin.androidtv.ui.tv.focus.FocusAnchors
import org.jellyfin.androidtv.ui.tv.focus.anchorKeys
import org.jellyfin.androidtv.ui.tv.rows.ROW_RETRY_DELAYS_MS
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaType
import timber.log.Timber
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException

/** State of the library's display preferences. */
enum class LibrarySettingsState {
	LOADING,
	LOADED,

	/** Could not be loaded: the defaults hold locally and nothing is saved until the library is opened again. */
	FAILED,
}

/** The card the selection is on: at once with [settled] false, after it rested for [SELECTION_DELAY_MS] with true. */
data class LibrarySelection(
	/** -1 when no card is selected (new query, empty grid). */
	val index: Int,
	val entry: LibraryEntry?,
	val settled: Boolean,
)

/**
 * A jump of the letter bar: the grid scrolls to [index] (the first title with [letter]) and focuses it. [id] tells two
 * jumps to the same place apart. The screen calls [LibraryBrowseViewModel.onJumpHandled] once it went there.
 */
data class LibraryJump(
	val letter: String,
	val index: Int,
	/** The query generation the index belongs to (LibraryPage.generation). */
	val generation: Int,
	val id: Int,
)

/**
 * Where a jump of the letter bar goes ([index] in the grid) while the pages up to it still load, with the [pages] of the
 * load built so far (LibraryPendingPages.pages). The screen loads the covers of the lines it will show from here and
 * from the cards in the grid ([cardsIn]), so the grid does not land on empty cards. Comes anew with every page built.
 */
class LibraryJumpPreview(
	val index: Int,
	val pages: Map<Int, List<LibraryEntry>>,
	/** The query generation the index belongs to (LibraryPage.generation). */
	val generation: Int,
	/** The jump it belongs to (LibraryJump.id). */
	val id: Int,
) {
	/** The cards at [indices] that are there already: in the grid ([loaded]) or on a page on its way. */
	fun cardsIn(indices: IntRange, loaded: List<LibraryEntry>): List<LibraryEntry> = indices.mapNotNull { index ->
		loaded.getOrNull(index) ?: pages.firstNotNullOfOrNull { (start, cards) -> cards.getOrNull(index - start) }
	}
}

/** Time the selection has to rest before the info row and the backdrop follow it, as in the leanback grid. */
const val SELECTION_DELAY_MS = 250L

/**
 * Time the focus has to rest on a title before the header asks for its media details: moving on quickly asks for none,
 * and the answer still comes about as early as the info row it ends ([SELECTION_DELAY_MS]).
 */
const val MEDIA_DETAILS_DELAY_MS = 150L

/** The media details of the titles shown last, kept so going back and forth asks the server only once. */
private const val MEDIA_DETAILS_CACHE = 64

/**
 * The media details of title [itemId] for the header of the grid (resolution, range, sound, subtitles): its first media
 * source, null when it has none. The pages of the grid come without them (LIBRARY_GRID_FIELDS).
 */
class LibraryMediaDetails(val itemId: UUID, val source: MediaSourceInfo?)

/**
 * Whether the header shows media details for this item, which the grid then asks for: a file (video or audio) with
 * media sources, not a folder, series, collection, album or artist.
 */
fun BaseItemDto.hasLibraryMediaDetails(): Boolean =
	isFolder != true && (mediaType == MediaType.VIDEO || mediaType == MediaType.AUDIO)

/** Time after coming back before the focused card is loaded again, so it does not hold up the landing (leanback grid). */
const val RESUME_REFRESH_DELAY_MS = 500L

/** Several changes in a row are one. */
private const val CHANGE_DEBOUNCE_MS = 500L

/** So many cards that are not where they were are asked for one by one. */
private const val MAX_MISSING = 10

/**
 * Time the letter index waits after the first page of a library came, so the covers of the first screen get the
 * connections first; a jump before it is there is counted on the server.
 */
const val LETTER_INDEX_DELAY_MS = 500L

/**
 * Pauses before the first page of a query is asked for again after it failed (server busy, starting or not reachable);
 * the last one repeats for as long as the library is shown.
 */
val FIRST_PAGE_RETRY_DELAYS_MS = listOf(2_000L, 5_000L, 10_000L, 30_000L)

/**
 * Where the focus goes after the entries changed: the focused card by its [key] where it is now, else (it left) the card
 * that took its place at [index], or -1 when the grid is empty. The card is searched outward from [index], where it usually still is, without a list of all keys (up to the whole library after the background loading).
 */
fun libraryFocusAfterChange(keys: AnchorKeys, key: String?, index: Int): Int {
	val found = if (key == null) -1 else FocusAnchors.indexOf(keys, key, index)
	return when {
		found >= 0 -> found
		index < 0 -> index
		else -> index.coerceAtMost(keys.size - 1)
	}
}

/**
 * State and queries of a library grid: display preferences, sorting and filters, the pages, the focused card and the
 * delayed selection, refreshing changed and deleted items. Holds no context, so the logic runs in JVM tests; names,
 * strings and the backdrop stay with the page.
 *
 * The first query starts once the preferences are loaded (or failed) and a card factory is there, from the constructor
 * or the first [updateLayout] (the page needs the preferences to work out the card size first).
 */
class LibraryBrowseViewModel(
	val folder: BaseItemDto,
	val kind: LibraryQueryKind,
	private val sources: LibrarySourceFactory,
	private val settingsAccess: LibrarySettingsAccess,
	private val refreshSignals: LibraryRefreshSignals,
	private val itemLoader: LibraryItemLoader,
	entryFactory: LibraryEntryFactory? = null,
	/** Where the cards and the letter index are built (Dispatchers.Default; tests pass their own). */
	private val workContext: CoroutineContext = Dispatchers.Default,
	pageSize: Int = LibraryPager.PAGE_SIZE,
	/** The media details of the selected title for the header; none by default. */
	private val mediaDetailsLoader: LibraryMediaDetailsLoader = LibraryMediaDetailsLoader { null },
	/** The most titles of a query that load in the background ([loadInBackground]), 0 for none. */
	private val backgroundLimit: Int = LibraryPager.BACKGROUND_LIMIT,
	/** Keeps the first cards for the next visit. */
	private val store: LibraryFirstCards = LibraryFirstCards.None,
) : ViewModel() {
	/** Key of the display preferences; without one the item id (users have settings stored under it). */
	val preferencesId: String = folder.displayPreferencesId ?: folder.id.toString()

	/** The sort options of this library in menu order. */
	val sortChoices: List<SortOption> = SortOption.forCollectionType(folder.collectionType)

	@Volatile
	private var entryFactory: LibraryEntryFactory? = entryFactory
	private val pager = LibraryPager(
		entryFactory = CurrentEntryFactory(),
		scope = viewModelScope,
		pageSize = pageSize,
		workContext = workContext,
	)

	private val _settingsState = MutableStateFlow(LibrarySettingsState.LOADING)
	val settingsState: StateFlow<LibrarySettingsState> = _settingsState.asStateFlow()

	private val _settings = MutableStateFlow<LibrarySettings?>(null)

	/** The loaded preferences (defaults when loading failed), null while loading. */
	val settings: StateFlow<LibrarySettings?> = _settings.asStateFlow()

	private val _query = MutableStateFlow(LibraryQueryState(sort = LibrarySettings().sortOption(sortChoices)))
	val query: StateFlow<LibraryQueryState> = _query.asStateFlow()

	private val _chips = MutableStateFlow(_query.value.chips(kind))
	val chips: StateFlow<LibraryChipState> = _chips.asStateFlow()

	val page: StateFlow<LibraryPage> = pager.state

	private val _focusedIndex = MutableStateFlow(-1)

	/** Position of the focused card, -1 without one; follows the card when cards before it leave the grid. */
	val focusedIndex: StateFlow<Int> = _focusedIndex.asStateFlow()

	/** Key of the focused card (the anchor for coming back), null without one. */
	var focusedKey: String? = null
		private set

	private val _selection = MutableStateFlow(LibrarySelection(-1, null, settled = true))
	val selection: StateFlow<LibrarySelection> = _selection.asStateFlow()

	private val _jump = MutableStateFlow<LibraryJump?>(null)

	/** Where the letter bar wants the grid to go, null when there is nothing to do (see [jumpToLetter]). */
	val jump: StateFlow<LibraryJump?> = _jump.asStateFlow()

	private val _jumpPreview = MutableStateFlow<LibraryJumpPreview?>(null)

	/**
	 * The latest jump of the letter bar with the pages that came on its way, see [LibraryJumpPreview]; null once it failed,
	 * was dropped or the grid went there.
	 */
	val jumpPreview: StateFlow<LibraryJumpPreview?> = _jumpPreview.asStateFlow()

	private val _mediaDetails = MutableStateFlow<LibraryMediaDetails?>(null)

	/**
	 * The media details of the selected title once they are there (or of the title selected before: the header checks
	 * [LibraryMediaDetails.itemId]), see [requestMediaDetails].
	 */
	val mediaDetails: StateFlow<LibraryMediaDetails?> = _mediaDetails.asStateFlow()

	// Least recently used first; only touched on the main thread
	private val mediaDetailsCache = object : LinkedHashMap<UUID, LibraryMediaDetails>(MEDIA_DETAILS_CACHE, LOAD_FACTOR, true) {
		override fun removeEldestEntry(eldest: MutableMap.MutableEntry<UUID, LibraryMediaDetails>?) = size > MEDIA_DETAILS_CACHE
	}
	private var mediaDetailsJob: Job? = null
	private var mediaDetailsId: UUID? = null

	// The unwatched filter as stored: artist grids do not use it but must not overwrite it
	private var storedUnwatched = false
	private var started = false
	private var opened = false
	// Whether the screen is shown: signals wait, the background loading pauses while it is not
	private val visible = MutableStateFlow(false)
	private var settingsHintPending = false
	private var selectionJob: Job? = null
	private var resumeJob: Job? = null
	private var jumpJob: Job? = null
	private var jumpCount = 0

	/** The letter index of the running query: on its way, there (null when it could not be made), or null without one. */
	private var letterIndex: Deferred<LibraryLetterIndex?>? = null
	private var letterIndexJob: Job? = null
	private var backgroundJob: Job? = null
	private var firstPageRetryJob: Job? = null
	private var firstCardsJob: Job? = null

	/** The query generation whose letter index a jump made anew already (checkPlace), -1 for none. */
	private var letterIndexRenewed = -1

	/** The source of the running query (the letter bar counts with it). */
	private var source: LibrarySource? = null

	init {
		viewModelScope.launch { loadSettings() }
	}

	private suspend fun loadSettings() {
		val loaded = try {
			settingsAccess.load(preferencesId)
		} catch (error: CancellationException) {
			throw error
		} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
			Timber.w(error, "Library preferences could not be loaded")
			null
		}
		val settings = loaded ?: LibrarySettings()
		storedUnwatched = settings.unwatched
		setQuery(
			LibraryQueryState(
				sort = settings.sortOption(sortChoices),
				favorites = settings.favorites,
				unwatched = settings.unwatched && kind.supportsUnwatched,
			)
		)
		_settings.value = settings
		settingsHintPending = loaded == null
		_settingsState.value = if (loaded == null) LibrarySettingsState.FAILED else LibrarySettingsState.LOADED
		startIfReady()
	}

	/** True once after the preferences could not be loaded: the screen shows a short hint. */
	fun takeSettingsFailedHint(): Boolean = settingsHintPending.also { settingsHintPending = false }

	private fun startIfReady() {
		if (started || entryFactory == null || _settingsState.value == LibrarySettingsState.LOADING) return
		started = true
		// Every new query is a new generation of the pager: it cancels the old one and drops its late answers
		viewModelScope.launch {
			_query.collect { query ->
				val source = sources.create(folder, kind, query)
				this@LibraryBrowseViewModel.source = source
				// Only when it opens: a new sorting or filter shows other titles than the last visit
				val first = !opened
				opened = true
				pager.load(if (first && query.isKept) store::read else null, source)
				keepFirstCards(page.value.generation)
				loadLetterIndex(source, query, page.value.generation, LETTER_INDEX_DELAY_MS)
				loadInBackground(page.value.generation)
				retryFirstPage(page.value.generation)
			}
		}
	}

	/** The focus follows its card from the stored ones to those of the server, which are kept for the next visit. */
	private fun keepFirstCards(generation: Int) {
		firstCardsJob?.cancel()
		firstCardsJob = viewModelScope.launch {
			val loaded = page.first { it.generation != generation || it.total >= 0 }
			if (loaded.generation != generation) return@launch
			followFocus()
			storeFirstCards()
		}
	}

	private suspend fun storeFirstCards() {
		if (_query.value.isKept) store.write(page.value.entries.take(FIRST_CARDS).map { it.item })
	}

	/**
	 * New card style (image type, card size): builds the cards again from the loaded items without a
	 * new query; focus and position stay. The first call starts the grid if the constructor got no factory.
	 */
	fun updateLayout(entryFactory: LibraryEntryFactory) {
		this.entryFactory = entryFactory
		if (started) pager.rebuild() else startIfReady()
	}

	/** Sorts by the field of [option]; the one that sorts already turns around. */
	fun setSort(option: SortOption) = changeQuery(save = true) { query ->
		if (option.value == query.sort.value) return@changeQuery query.copy(sort = query.sort.reversed())
		// The letter filter only goes with sorting by name
		query.copy(sort = option, letter = query.letter.takeIf { option.value == ItemSortBy.SORT_NAME })
	}

	fun toggleFavorites() = changeQuery(save = true) { it.copy(favorites = !it.favorites) }

	fun toggleUnwatched() {
		if (!kind.supportsUnwatched) return
		changeQuery(save = true) { it.copy(unwatched = !it.unwatched) }
	}

	/** Genre filter, null for all genres; not saved, it lasts while the library is open. */
	fun setGenre(genre: String?) = changeQuery(save = false) { it.copy(genre = genre) }

	fun setDecade(decade: Int?) = changeQuery(save = false) { it.copy(decade = decade) }

	fun toggleUhd() = changeQuery(save = false) { it.copy(uhd = !it.uhd) }

	fun setStudio(studio: LibraryStudio?) = changeQuery(save = false) { it.copy(studio = studio) }

	fun clearExtraFilters() = changeQuery(save = false) { it.withoutExtraFilters() }

	/**
	 * Letter filter ("#" or null for all; the active letter again turns it off, as in the leanback grid), only when sorted
	 * by name; not saved, it lasts while the library is open.
	 */
	fun setLetter(letter: String?) = changeQuery(save = false) { query ->
		val value = letter?.takeUnless { it == "#" || it == query.letter }
		if (value != null && query.sort.value != ItemSortBy.SORT_NAME) query else query.copy(letter = value)
	}

	/**
	 * The letter bar: goes to the first title starting with [letter] in the running query and sorting, without filtering
	 * (only the A–Z chip filters, [setLetter]); every title stays. The place is the number of titles before the letter
	 * ([libraryLetterRange]): from the letter index of the query when it is there ([LibraryLetterIndex]), else counted
	 * by the server (while the index still loads, whichever answers first). The pages up to it are loaded side by side,
	 * a place from the index is checked against them ([libraryLetterPlace]), then [jump] names it; meanwhile
	 * [jumpPreview] shows the pages that came, for the covers, also those of a load the jump only waits for. [ALL_LETTERS] goes
	 * to the first title with a digit or sign: the start, or descending the place after the lowest letter of the bar's
	 * [alphabet]. Descending sorting counts from the end of the alphabet. Only when sorted by name: the old grid showed
	 * the bar only then, and by another field a letter has no place, so nothing happens. A new pick or a new query
	 * drops a jump still on its way; a failed count or page leaves the grid where it is. [window] names the cards the grid
	 * will show around a place (with the number of titles, -1 while unknown): they are asked for first and on their own
	 * (LibraryPager.loadThrough); null loads whole pages.
	 */
	fun jumpToLetter(
		letter: String,
		alphabet: String = LIBRARY_LETTERS,
		window: ((index: Int, total: Int) -> IntRange?)? = null,
	) {
		val query = _query.value
		if (query.sort.value != ItemSortBy.SORT_NAME) return
		val source = source ?: return
		val generation = page.value.generation
		jumpJob?.cancel()
		_jumpPreview.value = null
		val id = ++jumpCount
		jumpJob = viewModelScope.launch {
			var jumped = false
			try {
				val range = libraryLetterRange(letter, query.sort.order, alphabet)
				val (target, fromIndex) = placeOf(source, range) ?: return@launch
				val loadTo: suspend (Int) -> Int? = { place -> loadJumpPages(place, window, generation, id) }
				val index = loadTo(target)
					?.let { loaded -> checkPlace(loaded, target, fromIndex, range, source, query, generation, loadTo) } ?: return@launch
				if (page.value.generation != generation || _query.value != query) return@launch
				_jump.value = LibraryJump(letter, index, generation, id)
				jumped = true
			} finally {
				// A jump that does not come about (failed, dropped) leaves no covers to load; one that does keeps them until
				// the grid went there (onJumpHandled)
				if (!jumped) dropJumpPreview(id)
			}
		}
	}

	/*
	 * The pages up to the place [target] of jump [id] (LibraryPager.loadThrough, with the grid's [window] there), each
	 * shown in [jumpPreview] as soon as it is built, also those of a load started by an earlier jump this one waits for.
	 */
	private suspend fun loadJumpPages(
		target: Int,
		window: ((index: Int, total: Int) -> IntRange?)?,
		generation: Int,
		id: Int,
	): Int? = coroutineScope {
		val watch = launch {
			pager.pending.collect { pending ->
				// The pages go on loading after a new pick or query: only the latest jump shows them
				if (pending.generation == generation && jumpCount == id && isActive) {
					_jumpPreview.value = LibraryJumpPreview(target, pending.pages, generation, id)
				}
			}
		}
		pager.loadThrough(target, window?.invoke(target, page.value.total)).also { watch.cancel() }
	}

	// Only the preview of jump [id]: a newer jump may have shown its own already
	private fun dropJumpPreview(id: Int) {
		_jumpPreview.update { preview -> preview?.takeUnless { it.id == id } }
	}

	/*
	 * The place of a letter: the number of titles in [range], 0 without one (the start). From the letter index when it is
	 * there; while it still loads a count on the server races it; without one (failed, too many titles, another sorting)
	 * the server counts. Second is whether it comes from the letter index. Null when neither can tell.
	 */
	private suspend fun placeOf(source: LibrarySource, range: LibraryNameRange?): Pair<Int, Boolean>? {
		if (range == null) return 0 to false
		val pending = letterIndex
		if (pending == null || (pending.isCompleted && pending.await() == null)) {
			return countBefore(source, range)?.let { it to false }
		}
		if (pending.isCompleted) return pending.await()?.let { it.count(range) to true }
		return coroutineScope {
			val count = async { countBefore(source, range) }
			select {
				pending.onAwait { index ->
					if (index != null) {
						count.cancel()
						index.count(range) to true
					} else {
						count.await()?.let { it to false }
					}
				}
				count.onAwait { counted ->
					// The index goes on loading for the next jump
					if (counted != null) {
						counted to false
					} else {
						pending.await()?.let { it.count(range) to true }
					}
				}
			}
		}
	}

	/*
	 * A place from the letter index, checked against the pages now loaded up to it: when the titles there do not fit the
	 * letter, the jump goes where they do. The library may have changed since the index was made, so it is made anew, but
	 * once per query only: when the pages still differ, the server orders some names its own way (Ñ, Ä after N or A rather
	 * than after Z), which no new index changes, and the jumps there keep correcting without loading all names each time.
	 * When the place lies beyond the loaded pages (more titles came before it than they reach past it), the server counts
	 * it for this jump and [loadTo] loads the pages up to the counted place; null when that fails.
	 */
	@Suppress("LongParameterList")
	private suspend fun checkPlace(
		loaded: Int,
		target: Int,
		fromIndex: Boolean,
		range: LibraryNameRange?,
		source: LibrarySource,
		query: LibraryQueryState,
		generation: Int,
		loadTo: suspend (Int) -> Int?,
	): Int? {
		if (!fromIndex || range == null || loaded != target) return loaded
		val place = libraryLetterPlace(loaded, page.value.entries, range)
		if (place == loaded || page.value.generation != generation || _query.value != query) return place
		if (letterIndexRenewed != generation) {
			letterIndexRenewed = generation
			loadLetterIndex(source, query, generation, delayMs = 0)
		}
		if (place != null) return place
		val counted = countBefore(source, range) ?: return null
		return loadTo(counted)
	}

	/*
	 * The letter index of the query of [generation] (only sorted by name, where the letter bar is), made once its first
	 * page is there and after [delayMs] more, so the covers of the first screen go first: from the loaded cards when that
	 * page holds every title, else with one light request for all of them, unless the library is too big for that. A new
	 * query drops it, a failure leaves the jumps to the count on the server. When the first page itself failed, the jumps
	 * count meanwhile and the index follows once a later load of the same query brings it (Retry, or the pages of a jump).
	 */
	private fun loadLetterIndex(source: LibrarySource, query: LibraryQueryState, generation: Int, delayMs: Long) {
		letterIndexJob?.cancel()
		letterIndex = null
		if (query.sort.value != ItemSortBy.SORT_NAME) return
		// Never cancelled itself: a jump waiting for it gets null (and counts) when the load is dropped
		var result = CompletableDeferred<LibraryLetterIndex?>()
		letterIndex = result
		letterIndexJob = viewModelScope.launch {
			while (true) {
				try {
					result.complete(makeLetterIndex(source, generation, delayMs))
				} finally {
					result.complete(null)
				}
				// Made, or none for this query (too big, the light request failed, a new query): nothing more to wait for
				val now = page.value
				if (result.await() != null || now.generation != generation || now.total >= 0) break
				val next = page.first { it.generation != generation || it.total >= 0 }
				if (next.generation != generation) break
				result = CompletableDeferred()
				letterIndex = result
			}
		}
	}

	/*
	 * The rest of the query of [generation] in the background (LibraryPager.loadInBackground), up to [backgroundLimit]
	 * titles, so a later jump of the letter bar only scrolls. It starts once the first page is there and its letter index
	 * too, at least LETTER_INDEX_DELAY_MS after the page, so the covers of the first screen and the index go first, and pauses
	 * while the screen is hidden. A new query drops it (LibraryPager.load), leaving the library ends it with this scope.
	 */
	private fun loadInBackground(generation: Int) {
		backgroundJob?.cancel()
		if (backgroundLimit <= 0) return
		backgroundJob = viewModelScope.launch {
			val first = page.first { it.generation != generation || (!it.loading && it.error == null && it.total >= 0) }
			if (first.generation != generation) return@launch
			// Also without a letter index (another sorting, too big, failed) the covers of the first screen go first
			val index = letterIndex
			coroutineScope {
				launch { delay(LETTER_INDEX_DELAY_MS) }
				index?.await()
			}
			if (page.value.generation != generation) return@launch
			pager.loadInBackground(backgroundLimit) { visible.first { it } }
		}
	}

	/*
	 * Asks for the first page of the query of [generation] again when it failed, after the pauses of
	 * FIRST_PAGE_RETRY_DELAYS_MS: without cards there is no step that would try it again (loadMoreIfNeeded), so the grid
	 * stayed empty until the user left the library. Only while the screen is shown; a new query drops it, the first cards
	 * (or an empty answer) end it.
	 */
	private fun retryFirstPage(generation: Int) {
		firstPageRetryJob?.cancel()
		firstPageRetryJob = viewModelScope.launch {
			var failures = 0
			while (true) {
				val now = page.first { it.generation != generation || !it.loading }
				if (now.generation != generation || now.error == null || (now.entries.isNotEmpty() && !now.stored)) return@launch
				delay(FIRST_PAGE_RETRY_DELAYS_MS[failures.coerceAtMost(FIRST_PAGE_RETRY_DELAYS_MS.lastIndex)])
				failures++
				visible.first { it }
				// Coming back may have asked for it meanwhile (onResumed): then this only waits for the answer
				if (page.value.generation == generation) retry()
			}
		}
	}

	private suspend fun makeLetterIndex(source: LibrarySource, generation: Int, delayMs: Long): LibraryLetterIndex? {
		val first = page.first { it.generation != generation || (!it.loading && it.total >= 0) || it.error != null }
		if (first.generation != generation || first.error != null) return null
		if (first.fullyLoaded) return LibraryLetterIndex.of(first.entries)
		if (first.total > LibraryLetterIndex.MAX_TITLES) return null
		delay(delayMs)
		val names = try {
			source.sortNames()
		} catch (error: CancellationException) {
			throw error
		} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
			Timber.w(error, "Unable to load the letter index")
			null
		} ?: return null
		// Thousands of names in lower case: not on the main thread, the grid has just opened and scrolls
		return withContext(workContext) { LibraryLetterIndex(names) }
	}

	// The number of titles in [range] (the place of a letter) counted by the server, null when it can not be counted
	private suspend fun countBefore(source: LibrarySource, range: LibraryNameRange): Int? {
		return try {
			source.count(range)
		} catch (error: CancellationException) {
			throw error
		} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
			Timber.w(error, "Unable to find the place of a letter")
			null
		}
	}

	/** The screen went to [jump] (or gave it up): it is not carried out again, and its covers are no longer loaded ahead. */
	fun onJumpHandled(jump: LibraryJump) {
		_jump.compareAndSet(jump, null)
		dropJumpPreview(jump.id)
	}

	private fun changeQuery(save: Boolean, change: (LibraryQueryState) -> LibraryQueryState) {
		// Before the preferences are there the query is not known yet, and they would overwrite the change
		if (_settingsState.value == LibrarySettingsState.LOADING) return
		val before = _query.value
		val after = change(before)
		if (after == before) return
		// A jump of the letter bar belongs to the old query
		jumpJob?.cancel()
		_jump.value = null
		_jumpPreview.value = null
		setQuery(after)
		select(-1)
		if (save && _settingsState.value == LibrarySettingsState.LOADED) {
			if (kind.supportsUnwatched) storedUnwatched = after.unwatched
			settingsAccess.saveFilters(preferencesId, after.favorites, storedUnwatched, after.sort.value, after.sort.order)
		}
	}

	private fun setQuery(query: LibraryQueryState) {
		_query.value = query
		_chips.value = query.chips(kind)
	}

	/** A card got the focus: remembers it, starts the delayed selection anew and loads more near the end. */
	fun onFocused(index: Int) {
		select(index)
		pager.loadMoreIfNeeded(index)
	}

	// Every call starts the rest anew, also for the same card (it may come back from the chips or the menu)
	private fun select(index: Int) {
		val entry = page.value.entries.getOrNull(index)
		_focusedIndex.value = index
		focusedKey = entry?.model?.key
		_selection.value = LibrarySelection(index, entry, settled = false)
		requestMediaDetails(entry)
		selectionJob?.cancel()
		selectionJob = viewModelScope.launch {
			delay(SELECTION_DELAY_MS)
			val settledIndex = _focusedIndex.value
			_selection.value = LibrarySelection(settledIndex, page.value.entries.getOrNull(settledIndex), settled = true)
		}
	}

	/*
	 * The media details of the focused title for the header: known ones (a title loaded with them, the cache) at once,
	 * else asked for once the focus rested [MEDIA_DETAILS_DELAY_MS] on it. Moving on cancels the request; the same title
	 * again keeps it. A failure shows none and asks again next time.
	 */
	private fun requestMediaDetails(entry: LibraryEntry?) {
		val item = entry?.item
		if (item != null && item.id == mediaDetailsId && mediaDetailsJob?.isActive == true) return
		mediaDetailsJob?.cancel()
		mediaDetailsId = item?.id
		if (item == null || !item.hasLibraryMediaDetails()) return
		val id = item.id
		val known = item.mediaSources?.let { LibraryMediaDetails(id, it.firstOrNull()) } ?: mediaDetailsCache[id]
		if (known != null) {
			_mediaDetails.value = known
			return
		}
		mediaDetailsJob = viewModelScope.launch {
			delay(MEDIA_DETAILS_DELAY_MS)
			try {
				val details = LibraryMediaDetails(id, mediaDetailsLoader.load(id))
				mediaDetailsCache[id] = details
				_mediaDetails.value = details
			} catch (error: CancellationException) {
				throw error
			} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
				Timber.w(error, "Unable to load the media details of the selected title")
			}
		}
	}

	/** The focused entry, null without one. */
	fun focusedEntry(): LibraryEntry? = page.value.entries.getOrNull(_focusedIndex.value)

	/** Loads the page that failed again (the first page when coming back; later ones retry on the next step). */
	fun retry() = pager.retry()

	/**
	 * A step towards the end (Down or Right) at the last loaded line, where the focus can not move on: loads the next
	 * page now, also when it failed before (no card change, so [onFocused] would never try it again). Returns true while
	 * more is coming, so the screen can keep the step and carry it out once the page is there; false when every item is
	 * loaded.
	 */
	fun loadMoreAtEnd(): Boolean = pager.loadMore()

	/**
	 * An item changed (RefreshCurrentItem): loads it again. It leaves the grid when it no longer passes the filters or
	 * the server no longer has it (404); the card that then stands at its place takes the focus.
	 */
	fun onItemChanged(id: UUID) {
		viewModelScope.launch { refreshItem(id) }
	}

	/** False without an answer. */
	private suspend fun refreshItem(id: UUID): Boolean {
		if (page.value.entries.none { it.id == id }) return true
		val item = try {
			itemLoader.load(id)
		} catch (error: InvalidStatusException) {
			if (error.status != HTTP_NOT_FOUND) {
				Timber.w(error, "Unable to refresh the changed item")
				return false
			}
			null
		} catch (error: ApiClientException) {
			Timber.w(error, "Unable to refresh the changed item")
			return false
		}
		pager.replace(id, item?.takeIf { _query.value.matches(it, kind) })
		followFocus()
		return true
	}

	/** The titles watched or marked elsewhere, wherever they stand in the grid, as long as it is shown. */
	private suspend fun followChanges(): Unit = refreshSignals.changes.collectLatest {
		delay(CHANGE_DEBOUNCE_MS)
		val taken = refreshSignals.takeChangedItems()
		if (taken == null) anyChanged = true else changed += taken
		for (pause in listOf(0L) + ROW_RETRY_DELAYS_MS) {
			delay(pause)
			if (refreshChanged()) break
		}
	}

	/** Changed on the server, not loaded again yet. */
	private val changed = LinkedHashSet<UUID>()

	/** Changes may have been missed: the cards around the focus are asked for again, the whole library would be too much. */
	private var anyChanged = false

	/** True when nothing is left to do. */
	private suspend fun refreshChanged(): Boolean {
		if (anyChanged) {
			val missing = pager.refreshAround(_focusedIndex.value) ?: return false
			anyChanged = false
			// Watched meanwhile in a grid of unwatched titles, or only moved in the order
			changed += missing.take(MAX_MISSING)
			followFocus()
		}
		for (id in changed.toList()) if (refreshItem(id)) changed -= id
		return changed.isEmpty()
	}

	/**
	 * The screen is shown (again). The first time nothing happens. Coming back, a card deleted meanwhile leaves the grid
	 * at once. After a moment the first page of the query is loaded again and merged by id, as the leanback grid did
	 * when its view was built again: cards changed elsewhere (watched, favorite) update or leave the filtered grid,
	 * new items come in and the counter follows; focus, position and later pages stay. The focused card is loaded again
	 * too when it is not on the first page (progress, watched mark).
	 */
	fun onResumed(firstTime: Boolean) {
		visible.value = true
		resumeJob?.cancel()
		if (firstTime) {
			resumeJob = viewModelScope.launch { followChanges() }
			return
		}
		val deleted = refreshSignals.deletedItemId()
		if (deleted != null && page.value.entries.any { it.id == deleted }) {
			refreshSignals.takeDeletedItemId()
			pager.replace(deleted, null)
			followFocus()
		}
		resumeJob = viewModelScope.launch {
			delay(RESUME_REFRESH_DELAY_MS)
			refreshSignals.awaitPlaybackReported()
			if (!visible.value) return@launch
			// Nothing came the first time (server not reachable): ask again instead of leaving the grid empty
			if (page.value.total < 0 && page.value.error != null) {
				retry()
				return@launch followChanges()
			}
			val refreshed = refreshFirstPage()
			focusedEntry()?.takeUnless { refreshed?.contains(it.id) == true }?.let { onItemChanged(it.id) }
			if (refreshed == null) retryFirstPage()
			followChanges()
		}
	}

	/** The first page once more; null when the server does not answer. */
	private suspend fun refreshFirstPage(): Set<UUID>? = pager.refreshFirstPage()?.also {
		followFocus()
		storeFirstCards()
	}

	/** Without an answer the old state would stay until the next return. */
	private suspend fun retryFirstPage() {
		val generation = page.value.generation
		for (pause in ROW_RETRY_DELAYS_MS) {
			delay(pause)
			if (page.value.generation != generation || page.value.entries.isEmpty() || refreshFirstPage() != null) return
		}
	}

	/** The screen is hidden: signals wait until it is shown again. */
	fun onPaused() {
		visible.value = false
		resumeJob?.cancel()
	}

	/*
	 * After cards left or changed: the focused index follows its card; when the focused card itself left, the next one
	 * takes over. When the focused card stays but was built anew (new progress, watched mark, favorite), the selection
	 * names the new entry without starting the rest again, so the info row does not keep the old state.
	 */
	private fun followFocus() {
		val entries = page.value.entries
		val key = focusedKey ?: return
		val index = libraryFocusAfterChange(entries.anchorKeys { it.model.key }, key, _focusedIndex.value)
		val entry = entries.getOrNull(index)
		if (entry?.model?.key != key) return select(index)
		_focusedIndex.value = index
		val current = _selection.value
		if (current.index != index || current.entry !== entry) _selection.value = current.copy(index = index, entry = entry)
	}

	/** What a click on the card at [index] launches with: the loaded cards, the query type and the grid's sort order. */
	fun launchContext(index: Int): LaunchContext? {
		val entries = page.value.entries
		if (index !in entries.indices) return null
		val sort = _query.value.sort
		return LaunchContext(entries.map { it.row }, index, kind.queryType, sort.value, sort.order)
	}

	/** The factory of the current layout. Both ways are handed on: createAhead alone would fall back to create. */
	private inner class CurrentEntryFactory : LibraryEntryFactory {
		override fun create(item: BaseItemDto, key: String) = checkNotNull(entryFactory).create(item, key)

		override fun createAhead(item: BaseItemDto, key: String) = checkNotNull(entryFactory).createAhead(item, key)
	}

	private companion object {
		const val HTTP_NOT_FOUND = 404
		const val LOAD_FACTOR = 0.75f
	}
}
