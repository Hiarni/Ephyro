package org.jellyfin.androidtv.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.ui.tv.library.LibraryItemLoader
import org.jellyfin.androidtv.ui.tv.rows.GroupRowFactory
import org.jellyfin.androidtv.ui.tv.rows.ItemRow
import org.jellyfin.androidtv.ui.tv.rows.RowSelector
import org.jellyfin.androidtv.ui.tv.rows.buildGroupRows
import org.jellyfin.androidtv.ui.tv.rows.replaceItem
import org.jellyfin.androidtv.ui.tv.rows.withoutDeleted
import org.jellyfin.androidtv.ui.tv.rows.isDeleted
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import timber.log.Timber
import java.time.Instant
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * The rows found for [query] (trimmed), blank before the first search. Every search has a new [generation]; [failed]:
 * the server did not answer, so there may be more.
 */
class SearchResults(val query: String, val generation: Int, val rows: List<ItemRow>, val failed: Boolean = false)

class SearchViewModel(
	private val searchRepository: SearchRepository,
	private val itemLoader: LibraryItemLoader,
	private val history: SearchHistory,
	private val refresh: DataRefreshService,
	private val workContext: CoroutineContext = Dispatchers.Default,
	private val now: () -> Instant = Instant::now,
) : ViewModel() {
	companion object {
		private const val NOT_FOUND = 404
		private const val REFRESH_ATTEMPTS = 3
		private val debounceDuration = 600.milliseconds

		private val groups = mapOf(
			R.string.lbl_movies to setOf(BaseItemKind.MOVIE),
			R.string.lbl_series to setOf(BaseItemKind.SERIES),
			R.string.lbl_episodes to setOf(BaseItemKind.EPISODE),
			R.string.lbl_videos to setOf(BaseItemKind.VIDEO),
			R.string.lbl_programs to setOf(BaseItemKind.LIVE_TV_PROGRAM),
			R.string.channels to setOf(BaseItemKind.LIVE_TV_CHANNEL),
			R.string.lbl_playlists to setOf(BaseItemKind.PLAYLIST),
			R.string.lbl_artists to setOf(BaseItemKind.MUSIC_ARTIST),
			R.string.lbl_albums to setOf(BaseItemKind.MUSIC_ALBUM),
			R.string.lbl_songs to setOf(BaseItemKind.AUDIO),
			R.string.photo_albums to setOf(BaseItemKind.PHOTO_ALBUM),
			R.string.photos to setOf(BaseItemKind.PHOTO),
			R.string.lbl_collections to setOf(BaseItemKind.BOX_SET),
			R.string.lbl_people to setOf(BaseItemKind.PERSON),
		)
	}

	private class Found(val query: String, val generation: Int, val groups: List<SearchResultGroup>, val failed: Boolean = false)

	private var factory: GroupRowFactory? = null
	private var searchJob: Job? = null
	private var refreshJob: Job? = null

	/** When the server was asked for what is shown. */
	private var searchedAt: Instant? = null
	private var previousQuery: String? = null

	/** The pause of [previousQuery] is over, the server was asked. */
	private var started = false
	private var found = Found("", 0, emptyList())
	private var build = 0

	private val _results = MutableStateFlow(SearchResults("", 0, emptyList()))
	val results = _results.asStateFlow()
	val selector = RowSelector(viewModelScope, results.map { it.rows })

	private val _recent = MutableStateFlow(history.read())

	/** The last searches of this account. */
	val recent = _recent.asStateFlow()

	/** [query] led somewhere: it was submitted, or something it found was opened. */
	fun remember(query: String) {
		history.add(query)
		_recent.value = history.read()
	}

	fun forgetRecent() {
		history.clear()
		_recent.value = emptyList()
	}

	/** The cards are built with [factory]; a new one builds them again. */
	fun setFactory(factory: GroupRowFactory) {
		this.factory = factory
		show(found, reuse = false)
	}

	fun searchImmediately(query: String) = searchDebounced(query, 0.milliseconds)

	/** Searches after [debounce] without another change; false when [query] is the one searched last. */
	fun searchDebounced(query: String, debounce: Duration = debounceDuration): Boolean {
		val trimmed = query.trim()
		if (trimmed == previousQuery) {
			// Submitted while the pause still runs, or again after the server did not answer: search now
			val failed = found.query == trimmed && found.failed
			if (debounce > Duration.ZERO || trimmed.isBlank() || (started && !failed)) return false
		}
		previousQuery = trimmed
		started = false

		searchJob?.cancel()

		if (trimmed.isBlank()) {
			show(Found(trimmed, found.generation + 1, emptyList()))
			return true
		}

		searchJob = viewModelScope.launch {
			delay(debounce)
			started = true

			val start = now()
			val results = ask(trimmed)
			searchedAt = start
			show(
				Found(
					query = trimmed,
					generation = found.generation + 1,
					groups = results.map { (stringRes, result) -> SearchResultGroup(stringRes, result.getOrNull().orEmpty()) },
					failed = results.any { (_, result) -> result.isFailure },
				)
			)
		}

		return true
	}

	private suspend fun ask(query: String) = coroutineScope {
		groups.map { (stringRes, itemKinds) -> async { stringRes to searchRepository.search(query, itemKinds) } }.awaitAll()
	}

	/** Back on the screen: what was watched or marked meanwhile shows its new state, at its place. */
	fun onResumed() {
		refreshJob?.cancel()
		refreshJob = viewModelScope.launch {
			if (found.query.isNotBlank() && searchedAt?.let(refresh::anythingSince) == true) {
				refresh.awaitPlaybackReported()
				searchAgain()
			}
			// Watched on another device, or the server only now knows the playback that ended here
			refresh.userDataUpdates.collectLatest {
				val shown = found.groups.flatMapTo(HashSet()) { group -> group.items.map { it.id } }
				if (searchedAt?.let { refresh.mayHaveChanged(shown, it) } != true || shown.isEmpty()) return@collectLatest
				delay(debounceDuration)
				searchAgain()
			}
		}
	}

	fun onPaused() {
		refreshJob?.cancel()
	}

	private suspend fun searchAgain() {
		repeat(REFRESH_ATTEMPTS) {
			val shown = found
			val start = now()
			val results = ask(shown.query)
			// The old results stay, the next return asks again
			if (results.any { (_, result) -> result.isFailure } || found.generation != shown.generation) return
			// Changed in the menu while the answer was on its way
			if (found !== shown) return@repeat
			searchedAt = start
			show(Found(shown.query, shown.generation, results.map { (stringRes, result) -> SearchResultGroup(stringRes, result.getOrThrow()) }))
			return
		}
	}

	private fun show(found: Found, reuse: Boolean = true) {
		this.found = found
		val factory = factory ?: return
		val current = ++build
		val previous = if (reuse) _results.value.rows else emptyList()
		viewModelScope.launch {
			val rows = withContext(workContext) { buildGroupRows(found.groups, previous, factory, found.generation) }
			if (build == current) _results.value = SearchResults(found.query, found.generation, rows, found.failed)
		}
	}

	private fun replace(id: UUID, item: BaseItemDto?) =
		show(Found(found.query, found.generation, found.groups.replaceItem(id, item), found.failed))

	private fun contains(id: UUID) = found.groups.any { group -> group.items.any { it.id == id } }

	/** Back from a page that deleted the item [id]. */
	fun onItemDeleted(id: UUID) {
		if (found.groups.none { group -> group.items.any { it.isDeleted(id) } }) return
		show(Found(found.query, found.generation, found.groups.withoutDeleted(id), found.failed))
	}

	/** Played or favorite changed in the menu. */
	fun onItemChanged(id: UUID) {
		viewModelScope.launch {
			if (!contains(id)) return@launch
			val item = try {
				itemLoader.load(id)
			} catch (error: CancellationException) {
				throw error
			} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
				if ((error as? InvalidStatusException)?.status != NOT_FOUND) {
					Timber.w(error, "Unable to refresh a search result")
					return@launch
				}
				null
			}
			replace(id, item)
		}
	}
}
