package org.jellyfin.androidtv.ui.tv.library

import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.Density
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.Extras
import org.jellyfin.androidtv.constant.GridDirection
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.preference.LibraryPreferences
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.browsing.BrowsingUtils
import org.jellyfin.androidtv.ui.home.HomeBackdrop
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncher
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.androidtv.ui.tv.card.CardListStyle
import org.jellyfin.androidtv.ui.tv.card.CardModelFactory
import org.jellyfin.androidtv.ui.tv.card.ProvideCardEnvironment
import org.jellyfin.androidtv.util.KeyProcessor
import org.jellyfin.androidtv.util.UiScale
import org.jellyfin.androidtv.util.perf.FrameRecorder
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.koin.android.ext.android.inject

/** Time the selection has to rest before the info row and the backdrop follow it, as in the leanback grid. */
private const val DETAIL_DELAY_MS = 250L

/** Height of the header and footer around the grid in dp, as the leanback grid reckons it. */
private const val GRID_CHROME_DP = 146.6f

/** Compose screens build this much of the list ahead of the visible part (fraction of the viewport). */
private const val CACHE_AHEAD = 1f
private const val CACHE_BEHIND = 0.5f

private val squarePosterTypes = setOf(
	BaseItemKind.AUDIO,
	BaseItemKind.GENRE,
	BaseItemKind.MUSIC_ALBUM,
	BaseItemKind.MUSIC_ARTIST,
	BaseItemKind.MUSIC_GENRE,
)

private data class SortChoice(val labelRes: Int, val sortBy: ItemSortBy, val order: SortOrder)

/**
 * Library grid in Compose, the successor of BrowseGridFragment (for now behind the developer switch). The pager and the
 * grid position live in the fragment, so they survive the trip to a details page and back like the leanback grid's
 * adapter did.
 */
@OptIn(FlowPreview::class, ExperimentalFoundationApi::class)
class TvLibraryFragment : Fragment() {
	private val api by inject<ApiClient>()
	private val userPreferences by inject<UserPreferences>()
	private val preferencesRepository by inject<PreferencesRepository>()
	private val backgroundService by inject<BackgroundService>()
	private val itemLauncher by inject<ItemLauncher>()
	private val keyProcessor by inject<KeyProcessor>()

	private lateinit var folder: BaseItemDto

	private class Setup(
		val preferences: LibraryPreferences,
		val geometry: LibraryGridGeometry,
		val pager: LibraryPager,
		val gridState: LazyGridState,
	)

	private val setup = MutableStateFlow<Setup?>(null)
	private val focusedIndex = mutableIntStateOf(-1)
	private val header = mutableStateOf(LibraryHeader("", null))
	private val filters = mutableStateOf(Filters())
	private val initialFocus = FocusRequester()

	private data class Filters(
		val favorites: Boolean = false,
		val unwatched: Boolean = false,
		val genre: String? = null,
		val letter: String? = null,
		val sort: SortChoice? = null,
	)

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		folder = Json.decodeFromString(BaseItemDto.serializer(), requireNotNull(requireArguments().getString(Extras.Folder)))
		header.value = LibraryHeader(folder.name.orEmpty(), null)

		lifecycleScope.launch {
			val preferences = preferencesRepository.loadLibraryPreferences(folder.displayPreferencesId ?: folder.id.toString())
			val geometry = calculateGeometry(preferences)
			val density = resources.displayMetrics.density
			val factory = CardModelFactory(
				context = requireContext().applicationContext,
				api = api,
				density = Density(density, resources.configuration.fontScale),
				watchedIndicator = userPreferences[UserPreferences.watchedIndicatorBehavior],
				lightMode = userPreferences[UserPreferences.lightModeEnabled],
			)
			val style = CardListStyle(
				imageType = preferences[LibraryPreferences.imageType],
				staticHeight = geometry.cardHeightDp,
				uniformAspect = true,
				showInfo = false,
			)
			val pager = LibraryPager(api, factory, style, lifecycleScope)
			filters.value = Filters(
				favorites = preferences[LibraryPreferences.filterFavoritesOnly],
				unwatched = preferences[LibraryPreferences.filterUnwatchedOnly],
				sort = sortChoices().firstOrNull { it.sortBy == preferences[LibraryPreferences.sortBy] } ?: sortChoices().first(),
			)
			setup.value = Setup(
				preferences = preferences,
				geometry = geometry,
				pager = pager,
				gridState = LazyGridState(LazyLayoutCacheWindow(CACHE_AHEAD, CACHE_BEHIND), 0, 0),
			)
			reload()
		}

		// The info row and the backdrop follow the selection once it rests
		lifecycleScope.launch {
			repeatOnLifecycle(Lifecycle.State.RESUMED) {
				snapshotFlow { focusedIndex.intValue }
					.distinctUntilChanged()
					.debounce(DETAIL_DELAY_MS)
					.collect { index -> showDetail(index) }
			}
		}
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
		val current by setup.collectAsState()
		val state = current ?: return@content
		val page by state.pager.state.collectAsState()
		val currentFilters by filters

		JellyfinTheme {
			ProvideCardEnvironment {
				TvLibraryScreen(
					page = page,
					geometry = state.geometry,
					gridState = state.gridState,
					focusedIndex = focusedIndex,
					header = { header.value },
					chips = LibraryChips(
						sortLabel = currentFilters.sort?.let { getString(it.labelRes) } ?: getString(R.string.lbl_sort_by),
						unwatched = currentFilters.unwatched,
						favorites = currentFilters.favorites,
						genre = currentFilters.genre,
						letters = currentFilters.sort?.sortBy == ItemSortBy.SORT_NAME,
						activeLetter = currentFilters.letter,
					),
					status = statusText(currentFilters),
					actions = actions,
					initialFocus = initialFocus,
				)
			}
		}
	}

	private val actions = LibraryActions(
		onClick = { index -> open(index) },
		onMenu = { index -> key(KeyEvent.KEYCODE_MENU, index) },
		onPlay = { index -> key(KeyEvent.KEYCODE_MEDIA_PLAY, index) },
		onFocused = { index -> onFocused(index) },
		onSort = { cycleSort() },
		onUnwatched = { updateFilters { it.copy(unwatched = !it.unwatched) } },
		onFavorites = { updateFilters { it.copy(favorites = !it.favorites) } },
		onGenre = {},
		onJump = {},
		onSettings = {},
		onLetter = { letter ->
			updateFilters { it.copy(letter = if (letter == "#" || letter == it.letter) null else letter) }
		},
	)

	private fun onFocused(index: Int) {
		FrameRecorder.markStep()
		focusedIndex.intValue = index
		val current = setup.value ?: return
		val entry = current.pager.state.value.entries.getOrNull(index) ?: return
		header.value = LibraryHeader(entry.row.getName(requireContext()).orEmpty(), null)
		current.pager.loadMoreIfNeeded(index)
	}

	private fun showDetail(index: Int) {
		val current = setup.value ?: return
		val entry = current.pager.state.value.entries.getOrNull(index)
		if (entry == null) {
			header.value = LibraryHeader(folder.name.orEmpty(), null)
			backgroundService.clearBackgrounds()
			return
		}
		if (HomeBackdrop.isLibraryEnabled(userPreferences, folder.id)) backgroundService.setBackground(entry.item)
		else backgroundService.clearBackgrounds()
		header.value = LibraryHeader(entry.row.getFullName(requireContext()).orEmpty(), entry.item)
	}

	private fun open(index: Int) {
		val current = setup.value ?: return
		val entries = current.pager.state.value.entries
		val entry = entries.getOrNull(index) ?: return
		// The launcher plays music from the loaded items; it still expects a leanback adapter
		val adapter = MutableObjectAdapter<Any>().apply { entries.forEach { add(it.row) } }
		itemLauncher.launch(entry.row, adapter, requireContext())
	}

	private fun key(keyCode: Int, index: Int): Boolean {
		val entry = setup.value?.pager?.state?.value?.entries?.getOrNull(index) ?: return false
		return keyProcessor.handleKey(keyCode, entry.row, requireActivity())
	}

	private fun cycleSort() {
		val choices = sortChoices()
		updateFilters { current ->
			val next = choices[(choices.indexOf(current.sort) + 1) % choices.size]
			current.copy(sort = next, letter = if (next.sortBy == ItemSortBy.SORT_NAME) current.letter else null)
		}
	}

	private fun updateFilters(change: (Filters) -> Filters) {
		val before = filters.value
		val after = change(before)
		if (after == before) return
		filters.value = after
		setup.value?.preferences?.let { preferences ->
			preferences[LibraryPreferences.filterFavoritesOnly] = after.favorites
			preferences[LibraryPreferences.filterUnwatchedOnly] = after.unwatched
			after.sort?.let {
				preferences[LibraryPreferences.sortBy] = it.sortBy
				preferences[LibraryPreferences.sortOrder] = it.order
			}
			lifecycleScope.launch { preferences.commit() }
		}
		focusedIndex.intValue = -1
		reload()
	}

	private fun reload() {
		val current = setup.value ?: return
		val choice = filters.value
		val sort = choice.sort ?: sortChoices().first()
		val itemFilters = buildList {
			if (choice.favorites) add(ItemFilter.IS_FAVORITE)
			if (choice.unwatched) add(ItemFilter.IS_UNPLAYED)
		}
		val request = BrowsingUtils.createBrowseGridItemsRequest(folder).copy(
			sortBy = setOf(sort.sortBy, ItemSortBy.SORT_NAME),
			sortOrder = setOf(sort.order),
			filters = itemFilters.takeIf { it.isNotEmpty() },
			genres = choice.genre?.let { setOf(it) },
			nameStartsWith = choice.letter,
		)
		current.pager.load(request)
	}

	private fun sortChoices(): List<SortChoice> {
		val tvShows = folder.collectionType == CollectionType.TVSHOWS
		return buildList {
			add(SortChoice(R.string.lbl_name, ItemSortBy.SORT_NAME, SortOrder.ASCENDING))
			add(SortChoice(if (tvShows) R.string.lbl_date_show_added else R.string.lbl_date_added, ItemSortBy.DATE_CREATED, SortOrder.DESCENDING))
			add(SortChoice(R.string.lbl_premier_date, ItemSortBy.PREMIERE_DATE, SortOrder.DESCENDING))
			add(SortChoice(R.string.lbl_rating, ItemSortBy.OFFICIAL_RATING, SortOrder.ASCENDING))
			add(SortChoice(R.string.lbl_community_rating, ItemSortBy.COMMUNITY_RATING, SortOrder.DESCENDING))
			add(SortChoice(R.string.lbl_critic_rating, ItemSortBy.CRITIC_RATING, SortOrder.DESCENDING))
			if (tvShows) {
				add(SortChoice(R.string.lbl_last_played, ItemSortBy.SERIES_DATE_PLAYED, SortOrder.DESCENDING))
				add(SortChoice(R.string.lbl_date_episode_added, ItemSortBy.DATE_LAST_CONTENT_ADDED, SortOrder.DESCENDING))
			} else {
				add(SortChoice(R.string.lbl_last_played, ItemSortBy.DATE_PLAYED, SortOrder.DESCENDING))
				if (folder.collectionType == CollectionType.MOVIES) add(SortChoice(R.string.lbl_runtime, ItemSortBy.RUNTIME, SortOrder.ASCENDING))
			}
		}
	}

	private fun statusText(filters: Filters): String {
		val parts = buildList {
			if (filters.unwatched) add(getString(R.string.lbl_unwatched))
			if (filters.favorites) add(getString(R.string.lbl_favorites))
			if (isEmpty()) add(getString(R.string.lbl_all_items))
			filters.genre?.let { add(getString(R.string.genre_filter_status, it)) }
		}
		val text = StringBuilder(getString(R.string.lbl_showing)).append(' ').append(parts.joinToString(" "))
		filters.letter?.let { text.append(' ').append(getString(R.string.lbl_starting_with)).append(' ').append(it) }
		text.append(' ').append(getString(R.string.lbl_from)).append(" '").append(folder.name.orEmpty()).append("' ")
		text.append(getString(R.string.lbl_sorted_by)).append(' ')
		text.append(getString(filters.sort?.labelRes ?: R.string.lbl_name))
		return text.toString()
	}

	private fun calculateGeometry(preferences: LibraryPreferences): LibraryGridGeometry {
		val metrics = resources.displayMetrics
		val vertical = preferences[LibraryPreferences.gridDirection] == GridDirection.VERTICAL
		val imageType = preferences[LibraryPreferences.imageType]
		val size = preferences[LibraryPreferences.posterSize]
		val lines = if (vertical) LibraryGridGeometryCalculator.defaultColumns(size, imageType)
		else LibraryGridGeometryCalculator.defaultRows(size, imageType)
		val square = folder.type in squarePosterTypes ||
			(folder.type == BaseItemKind.COLLECTION_FOLDER && folder.collectionType == CollectionType.MUSIC)

		return LibraryGridGeometryCalculator.calculate(
			vertical = vertical,
			lines = UiScale.scaleCount(requireContext(), lines),
			posterScale = preferences[LibraryPreferences.posterScale],
			imageType = imageType,
			squarePosters = square,
			gapDp = userPreferences[UserPreferences.coverSpacing],
			focusScale = resources.getFraction(R.fraction.card_scale_focus, 1, 1).toDouble(),
			gridWidthDp = Math.round(metrics.widthPixels / metrics.density),
			gridHeightDp = Math.round(metrics.heightPixels / metrics.density - GRID_CHROME_DP),
			gridWidthPx = metrics.widthPixels,
			density = metrics.density,
		)
	}
}
