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
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import timber.log.Timber
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/** One card of a library grid: the row item (for clicks, header and menu) and its finished card model. */
class LibraryEntry(val item: BaseItemDto, val row: BaseItemDtoBaseRowItem, val model: CardModel) {
	val id: UUID get() = item.id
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
 * server sends twice (the order changed between two pages) are left out, so keys stay unique.
 */
class LibraryPager(
	private val api: ApiClient,
	private val factory: CardModelFactory,
	private val style: CardListStyle,
	private val scope: CoroutineScope,
	private val pageSize: Int = PAGE_SIZE,
) {
	private val _state = MutableStateFlow(LibraryPage())
	val state: StateFlow<LibraryPage> = _state.asStateFlow()

	private var query: GetItemsRequest? = null
	private var job: Job? = null

	/** Starts again with [request] (without startIndex and limit). */
	fun load(request: GetItemsRequest) {
		job?.cancel()
		query = request
		_state.update { LibraryPage(loading = true, generation = it.generation + 1) }
		fetch(request, startIndex = 0)
	}

	/** Loads the next page once [focusedIndex] comes within about 60 items of the end of what is loaded. */
	fun loadMoreIfNeeded(focusedIndex: Int) {
		val current = _state.value
		if (current.loading || current.fullyLoaded || current.error != null) return
		if (focusedIndex < current.entries.size - (pageSize / LOAD_AHEAD_DIVISOR).toInt()) return
		val request = query ?: return
		_state.update { it.copy(loading = true) }
		fetch(request, startIndex = current.entries.size)
	}

	/** Loads the page that failed again. */
	fun retry() {
		val request = query ?: return
		val current = _state.value
		if (current.loading) return
		_state.update { it.copy(loading = true, error = null) }
		fetch(request, startIndex = current.entries.size)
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
			val row = BaseItemDtoBaseRowItem(item, old.row.preferParentThumb, old.row.staticHeight)
			entries[index] = LibraryEntry(item, row, factory.create(row, style, old.model.key))
			_state.value = current.copy(entries = entries)
		}
	}

	private fun fetch(request: GetItemsRequest, startIndex: Int) {
		val generation = _state.value.generation
		job = scope.launch {
			try {
				val response = withContext(Dispatchers.IO) {
					api.itemsApi.getItems(request.copy(startIndex = startIndex, limit = pageSize)).content
				}
				val known = _state.value.entries.mapTo(HashSet()) { it.id }
				val added = withContext(Dispatchers.Default) {
					response.items
						.filter { known.add(it.id) }
						.map { item ->
							val row = BaseItemDtoBaseRowItem(item, staticHeight = true)
							LibraryEntry(item, row, factory.create(row, style, item.id.toString()))
						}
				}
				_state.update { current ->
					if (current.generation != generation) current
					else current.copy(
						entries = current.entries + added,
						// An empty page ends the list even if the server counted more (items removed meanwhile)
						total = if (response.items.isEmpty()) current.entries.size else response.totalRecordCount,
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
