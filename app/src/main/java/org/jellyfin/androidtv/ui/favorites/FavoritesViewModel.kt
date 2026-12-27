package org.jellyfin.androidtv.ui.favorites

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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.data.repository.onWatchlist
import org.jellyfin.androidtv.ui.search.SearchResultGroup
import org.jellyfin.androidtv.ui.tv.library.LibraryItemLoader
import org.jellyfin.androidtv.ui.tv.rows.GroupRowFactory
import org.jellyfin.androidtv.ui.tv.rows.ItemRow
import org.jellyfin.androidtv.ui.tv.rows.RowSelector
import org.jellyfin.androidtv.ui.tv.rows.buildGroupRows
import org.jellyfin.androidtv.ui.tv.rows.replaceItem
import org.jellyfin.androidtv.util.apiclient.isFinalAnswer
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.personsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetPersonsRequest
import timber.log.Timber
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException

/** A list of what the user marked, with a page of its own: what is on it and which kinds have a row there. */
enum class MarkedList(val kinds: List<Pair<Int, BaseItemKind>>) {
	/** Everything with the heart. */
	FAVORITES(
		listOf(
			R.string.lbl_movies to BaseItemKind.MOVIE,
			R.string.lbl_series to BaseItemKind.SERIES,
			R.string.lbl_seasons to BaseItemKind.SEASON,
			R.string.lbl_episodes to BaseItemKind.EPISODE,
			R.string.lbl_videos to BaseItemKind.VIDEO,
			R.string.lbl_collections to BaseItemKind.BOX_SET,
			R.string.lbl_playlists to BaseItemKind.PLAYLIST,
			R.string.channels to BaseItemKind.TV_CHANNEL,
			R.string.lbl_artists to BaseItemKind.MUSIC_ARTIST,
			R.string.lbl_albums to BaseItemKind.MUSIC_ALBUM,
			R.string.lbl_songs to BaseItemKind.AUDIO,
			R.string.photos to BaseItemKind.PHOTO,
			R.string.lbl_people to BaseItemKind.PERSON,
		)
	) {
		override fun contains(item: BaseItemDto) = item.userData?.isFavorite == true
	},

	/** The films and series to watch later, without those seen by now. */
	WATCHLIST(listOf(R.string.lbl_movies to BaseItemKind.MOVIE, R.string.lbl_series to BaseItemKind.SERIES)) {
		override fun contains(item: BaseItemDto) = item.userData.onWatchlist && item.userData?.played != true
	};

	abstract operator fun contains(item: BaseItemDto): Boolean
}

/** Loads what is on the list, of one kind. */
fun interface FavoritesLoader {
	suspend fun load(kind: BaseItemKind): List<BaseItemDto>
}

private const val PAGE_SIZE = 200

/** All items of a list the server sends in pages: [page] gets the start and the size. */
internal suspend fun allPages(size: Int = PAGE_SIZE, page: suspend (start: Int, size: Int) -> List<BaseItemDto>): List<BaseItemDto> {
	val items = mutableListOf<BaseItemDto>()
	do {
		val next = page(items.size, size)
		items += next
	} while (next.size == size)
	return items
}

fun apiFavoritesLoader(api: ApiClient, list: MarkedList) = FavoritesLoader { kind ->
	withContext(Dispatchers.IO) {
		if (kind == BaseItemKind.PERSON) api.personsApi.getPersons(
			GetPersonsRequest(
				isFavorite = true,
				fields = ItemRepository.itemFields,
			)
		).content.items
		else allPages { start, size ->
			api.itemsApi.getItems(
				GetItemsRequest(
					isFavorite = true.takeIf { list == MarkedList.FAVORITES },
					filters = setOf(ItemFilter.LIKES).takeIf { list == MarkedList.WATCHLIST },
					includeItemTypes = setOf(kind),
					// A server that groups films into their collections would answer with those
					collapseBoxSetItems = false,
					recursive = true,
					sortBy = setOf(ItemSortBy.SORT_NAME),
					startIndex = start,
					limit = size,
					imageTypeLimit = 1,
					fields = ItemRepository.itemFields,
					enableTotalRecordCount = false,
				)
			).content.items
		}.filter { list == MarkedList.FAVORITES || it in list }
	}
}

/** The rows of the favorites; [rows] null while nothing is known yet, [unreachable] when the server did not answer. */
class FavoritesState(val rows: List<ItemRow>?, val unreachable: Boolean = false)

/**
 * Everything the user put on the [list], one row per kind. Loaded on every visit, so a heart set on a details page
 * shows up when coming back; what is known already stays on the screen meanwhile and when the server does not answer.
 */
class FavoritesViewModel(
	private val loader: FavoritesLoader,
	private val itemLoader: LibraryItemLoader,
	private val workContext: CoroutineContext = Dispatchers.Default,
	private val list: MarkedList = MarkedList.FAVORITES,
) : ViewModel() {
	private val kinds get() = list.kinds
	private var factory: GroupRowFactory? = null

	/** The factory that made the rows of [state]: another one makes all cards anew. */
	private var builtWith: GroupRowFactory? = null
	private var groups: List<SearchResultGroup>? = null
	private var job: Job? = null
	private var build = 0
	private val visible = MutableStateFlow(false)

	private val _state = MutableStateFlow(FavoritesState(rows = null))
	val state = _state.asStateFlow()
	val selector = RowSelector(viewModelScope, state.map { it.rows.orEmpty() })

	/** The cards are built with [factory]; a new one builds them again. */
	fun setFactory(factory: GroupRowFactory) {
		this.factory = factory
		groups?.let { show(it, unreachable = _state.value.unreachable) }
	}

	fun onResumed() {
		visible.value = true
		load()
	}

	fun onPaused() {
		visible.value = false
	}

	private fun load() {
		job?.cancel()
		job = viewModelScope.launch {
			var failures = 0
			var missing = kinds
			while (true) {
				val answers = coroutineScope { missing.map { (label, kind) -> async { label to request(kind) } }.awaitAll() }.toMap()
				val before = groups.orEmpty().associateBy { it.labelRes }
				val loaded = kinds.map { (label, _) -> SearchResultGroup(label, answers[label] ?: before[label]?.items.orEmpty()) }
				missing = missing.filter { (label, _) -> answers[label] == null }
				groups = loaded
				show(loaded, unreachable = missing.isNotEmpty())
				if (missing.isEmpty()) return@launch
				delay(RETRY_DELAYS_MS[failures.coerceAtMost(RETRY_DELAYS_MS.lastIndex)])
				failures++
				visible.first { it }
			}
		}
	}

	private suspend fun request(kind: BaseItemKind): List<BaseItemDto>? = try {
		loader.load(kind)
	} catch (error: CancellationException) {
		throw error
	} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
		Timber.w(error, "Failed to load favourite %s", kind)
		if (error.isFinalAnswer) emptyList() else null
	}

	private fun show(groups: List<SearchResultGroup>, unreachable: Boolean) {
		val factory = factory ?: return
		val current = ++build
		val previous = if (builtWith === factory) _state.value.rows.orEmpty() else emptyList()
		viewModelScope.launch {
			val rows = withContext(workContext) { buildGroupRows(groups, previous, factory) }
			if (build != current) return@launch
			_state.value = FavoritesState(rows, unreachable)
			builtWith = factory
		}
	}

	/** Played or favorite changed in the menu: refreshes the card; without its mark it leaves the page. */
	fun onItemChanged(id: UUID) {
		viewModelScope.launch {
			if (groups.orEmpty().none { group -> group.items.any { it.id == id } }) return@launch
			val item = try {
				itemLoader.load(id).takeIf { it in list }
			} catch (error: CancellationException) {
				throw error
			} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
				if ((error as? InvalidStatusException)?.status != NOT_FOUND) {
					Timber.w(error, "Unable to refresh a favourite")
					return@launch
				}
				null
			}
			val changed = groups.orEmpty().replaceItem(id, item)
			groups = changed
			show(changed, unreachable = _state.value.unreachable)
			// An answer still on its way may be older than this change
			if (job?.isActive == true) load()
		}
	}

	companion object {
		private const val NOT_FOUND = 404
		val RETRY_DELAYS_MS = listOf(2_000L, 5_000L, 10_000L, 30_000L)
	}
}
