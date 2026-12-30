package org.jellyfin.androidtv.ui.tv.library

import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil3.ImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.CardTitles
import org.jellyfin.androidtv.constant.CustomMessage
import org.jellyfin.androidtv.constant.GridDirection
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.data.repository.CustomMessageRepository
import org.jellyfin.androidtv.data.repository.ItemAhead
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.motion.MotionSettings
import org.jellyfin.androidtv.ui.home.HomeBackdrop
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncher
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.page.Page
import org.jellyfin.androidtv.ui.navigation.page.PageHost
import org.jellyfin.androidtv.ui.tv.card.CardImagePrefetcher
import org.jellyfin.androidtv.ui.tv.card.CardListStyle
import org.jellyfin.androidtv.ui.tv.card.CardModel
import org.jellyfin.androidtv.ui.tv.card.CardModelFactory
import org.jellyfin.androidtv.ui.tv.card.CardSettings
import org.jellyfin.androidtv.ui.tv.card.ProvideCardEnvironment
import org.jellyfin.androidtv.ui.tv.card.decodePlaceholders
import org.jellyfin.androidtv.ui.tv.card.titleBelowDp
import org.jellyfin.androidtv.ui.tv.focus.FocusAnchor
import org.jellyfin.androidtv.ui.tv.focus.ScrollPosition
import org.jellyfin.androidtv.ui.tv.focus.TvFocusViewModel
import org.jellyfin.androidtv.ui.tv.focus.anchorKeys
import org.jellyfin.androidtv.ui.tv.menu.TvItemMenus
import org.jellyfin.androidtv.util.KeyProcessor
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.UiScale
import org.jellyfin.androidtv.util.newMessages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.SortOrder
import org.koin.core.component.inject
import org.koin.core.parameter.parametersOf
import timber.log.Timber

/** Height of the header and footer around the grid in dp, as the leanback grid reckons it. */
private const val GRID_CHROME_DP = 146.6f

/** The settings dialog's window stays a moment after closing (DialogBase fades its scrim for 1 s). */
private const val DIALOG_GONE_MS = 1_100L

private val squarePosterTypes = setOf(
	BaseItemKind.AUDIO,
	BaseItemKind.GENRE,
	BaseItemKind.MUSIC_ALBUM,
	BaseItemKind.MUSIC_ARTIST,
	BaseItemKind.MUSIC_GENRE,
)

/** What the screen shows above the grid, opened from a chip. */
private sealed interface LibraryOverlay {
	data object Sort : LibraryOverlay
	data class Genre(val offer: LibraryGenreOffer.Menu) : LibraryOverlay
	data class Filter(val start: LibraryFilter? = null) : LibraryOverlay
	data class Decades(val decades: List<Int>) : LibraryOverlay
	data class Studios(val studios: List<LibraryStudio>) : LibraryOverlay
	data object Letters : LibraryOverlay
	data class Surprise(val item: BaseItemDto) : LibraryOverlay
}

/** The focus goes back to [chip] once its popover or dialog is gone; a [dialog] window lingers a moment. */
private class ChipFocusRequest(val chip: LibraryChipId, val dialog: Boolean)

/** What the cards are built from besides the item: a change builds them again (LibraryBrowseViewModel.updateLayout). */
private data class CardKey(
	val imageType: ImageType,
	val cardHeightDp: Int,
	val cellAspect: Float,
	val settings: CardSettings,
	val titles: CardTitles,
	val titleDp: Int,
)

/** The shape of the grid and its prefetch, which belongs to one grid state and the number of lines. */
private class GridLayout(val geometry: LibraryGridGeometry, val prefetch: LinePrefetch, val cards: CardKey)

/**
 * Library grid in Compose (every library: movies, shows, collections, music albums, artists, album artists, folders,
 * photo albums). A thin shell around [LibraryBrowseViewModel], which holds query, pages, selection and preferences;
 * this page turns them into texts, the card layout, the backdrop and the overlays (sort, genre, letter, settings).
 * The focused card and the grid position live in [TvFocusViewModel], so they survive the trip to a details page and
 * back (the view is built anew).
 */
@OptIn(ExperimentalFoundationApi::class)
class TvLibraryPage(
	host: PageHost,
	private val folder: BaseItemDto,
	/** Artists or album artists of a music library (music overview), null for item grids. */
	private val includeType: String?,
) : Page(host) {
	private val api by inject<ApiClient>()
	private val userPreferences by inject<UserPreferences>()
	private val motionSettings by inject<MotionSettings>()
	private val settingsAccess by inject<LibrarySettingsRepositoryAccess>()
	private val backgroundService by inject<BackgroundService>()
	private val itemAhead by inject<ItemAhead>()
	private val itemLauncher by inject<ItemLauncher>()
	private val navigationRepository by inject<NavigationRepository>()
	private val playbackHelper by inject<PlaybackHelper>()
	private val keyProcessor by inject<KeyProcessor>()
	private val customMessageRepository by inject<CustomMessageRepository>()
	private val imageLoader by inject<ImageLoader>()
	private val focusMemory by memory<TvFocusViewModel>()
	private val menus by lazy { TvItemMenus(keyProcessor, activity) }

	private val viewModel: LibraryBrowseViewModel by viewModel { parametersOf(folder, includeType) }

	private val layout = MutableStateFlow<GridLayout?>(null)

	// The display preferences the layout was made from
	private var layoutSettings: LibrarySettings? = null

	private val focusedIndex = mutableIntStateOf(-1)
	private val header = mutableStateOf(LibraryHeader("", null))
	// The media details the header asked for last (LibraryBrowseViewModel.mediaDetails)
	private val headerMedia = mutableStateOf<LibraryMediaDetails?>(null)
	private val overlay = mutableStateOf<LibraryOverlay?>(null)
	private val settingsOpen = mutableStateOf(false)
	private val chipFocus = mutableStateOf<ChipFocusRequest?>(null)
	private var genreJob: Job? = null
	private var filterJob: Job? = null
	private val filters by lazy { libraryFilters(folder, LibraryQueryKind.forFolder(folder, includeType)) }
	private var surpriseJob: Job? = null
	private val surprisePicker by lazy {
		SurprisePicker { query -> withContext(Dispatchers.IO) { api.itemsApi.getItems(surpriseRequest(folder, query)).content.items } }
	}
	// The state of the grid on screen, to save its real position before the grid takes a new shape
	private var shownGrid: LazyGridState? = null
	// The shape the grid state of the last layout change was made for: its position belongs to it
	private var positionShape: LibraryGridGeometry? = null
	private var imagePrefetcher: CardImagePrefetcher? = null
	// The covers where a jump of the letter bar lands: apart from the lines ahead, whose turns would cancel them
	private var jumpPrefetcher: CardImagePrefetcher? = null
	// The jump (LibraryJump.id) whose covers it loads: its next pages only add theirs, another jump starts anew
	private var jumpPrefetchId = -1
	private var resumedBefore = false
	// A query changed from the chips: its first page leaves the focus on the chip
	private var chipQueryPending = false

	override fun onCreate() {
		header.value = LibraryHeader(folder.name.orEmpty(), null)
		imagePrefetcher = CardImagePrefetcher(context.applicationContext, imageLoader)
		jumpPrefetcher = CardImagePrefetcher(context.applicationContext, imageLoader)
		// Created anew while the view model stayed (UI scale or theme changed): coming back checks deletions and the
		// focused item as after any other trip away
		resumedBefore = focusMemory.wasOnShow && viewModel.settings.value != null

		// The grid's shape needs the preferences; the first layout starts the query (see LibraryBrowseViewModel). Its
		// values come from the store the settings dialog changes, which may be newer than the loaded ones (the view model
		// outlived an earlier page) or hold local changes while the preferences can't be loaded
		lifecycleScope.launch {
			val settings = viewModel.settings.filterNotNull().first()
			val current = settingsAccess.current(viewModel.preferencesId) ?: settings
			layoutSettings = current
			applyLayout(current)
		}

		// Preferences that could not be loaded: the defaults hold and nothing is saved, said once
		lifecycleScope.launch {
			viewModel.settingsState.first { it != LibrarySettingsState.LOADING }
			if (viewModel.takeSettingsFailedHint()) {
				Toast.makeText(context, R.string.library_settings_unavailable, Toast.LENGTH_SHORT).show()
			}
		}

		// The counter follows the focused card also when cards before it leave the grid
		viewModel.focusedIndex
			.onEach { focusedIndex.intValue = it }
			.launchIn(lifecycleScope)

		// Title at once, info row and backdrop once the selection rests
		lifecycleScope.launch {
			repeatOnLifecycle(Lifecycle.State.RESUMED) {
				viewModel.selection.collect { selection -> showSelection(selection) }
			}
		}

		// The media details of the selected title come on their own, after the rest of the header
		viewModel.mediaDetails
			.onEach { headerMedia.value = it }
			.launchIn(lifecycleScope)

		// A jump of the letter bar: the covers of the screen it lands on load while the pages before it still come
		viewModel.jumpPreview
			.onEach { preview -> prefetchJump(preview) }
			.launchIn(lifecycleScope)

		// Favorite or played set from the menu: the changed card, not the focused one (the focus may have moved on)
		customMessageRepository.newMessages(lifecycle)
			.onEach { message -> if (message is CustomMessage.RefreshCurrentItem) viewModel.onItemChanged(message.itemId) }
			.launchIn(lifecycleScope)
	}

	@Composable
	override fun Content() {
		val current by layout.collectAsState()
		JellyfinTheme {
			ProvideCardEnvironment {
				val shown = current
				// Until the preferences are there only the library's name and the header bar, at their final places
				if (shown == null) TvLibraryLoading(folder.name.orEmpty())
				else LibraryContent(shown)
			}
		}
	}

	override fun onResume() {
		viewModel.onResumed(firstTime = !resumedBefore)
		// Back from elsewhere: cover spacing or the library's display preferences may have changed
		if (resumedBefore) refreshLayout()
		resumedBefore = true
		focusMemory.wasOnShow = true
	}

	override fun onPause() {
		viewModel.onPaused()
	}

	override fun onHide() {
		// The grid state refers to the layout of the view that is gone: holding it from the back stack would keep the
		// whole old screen with its cards and images in memory. The new view saves its position again; until then the
		// memory holds the position the old grid saved when it went away
		shownGrid = null
	}

	override fun onDestroy() {
		imagePrefetcher?.cancel()
		jumpPrefetcher?.cancel()
	}

	@Composable
	private fun LibraryContent(shown: GridLayout) {
		val page by viewModel.page.collectAsState()
		val chips by viewModel.chips.collectAsState()
		val jump by viewModel.jump.collectAsState()
		// Every new view (details page and back) and every new shape starts its grid where the last one was; new card
		// values alone keep the grid state
		val gridState = remember(shown.geometry, shown.prefetch) {
			val keys = viewModel.page.value.entries.anchorKeys { it.model.key }
			val memory = focusMemory.list
			// A new shape (settings dialog) starts where the remembered card is in view, not at an older position
			val position = shown.geometry.startPosition(
				saved = memory.initialPosition(keys),
				anchorIndex = memory.focusedIndex(keys),
				sameShape = positionShape == null || positionShape == shown.geometry,
			)
			positionShape = shown.geometry
			LazyGridState(position.index, position.offset, shown.prefetch)
		}
		SideEffect { shownGrid = gridState }

		TvLibraryScreen(
			page = page,
			geometry = shown.geometry,
			gridState = gridState,
			prefetch = shown.prefetch,
			focusedIndex = focusedIndex,
			focusMemory = focusMemory.list,
			header = { header.value },
			chips = LibraryChips(
				sortLabel = getString(chips.sort.nameRes),
				sortDescending = chips.sort.order == SortOrder.DESCENDING,
				unwatched = chips.unwatched,
				favorites = chips.favorites,
				genre = chips.genre,
				filters = chips.extraFilters.takeIf { filters.isNotEmpty() },
				letters = chips.letters,
				activeLetter = chips.activeLetter,
				showSettings = folder.displayPreferencesId != null,
				surprise = offersSurprise(folder),
			),
			status = statusText(chips),
			actions = actions,
			menus = menus,
			overlay = { anchors -> LibraryOverlays(anchors, chips) },
			keepChipFocus = { chipQueryPending.also { chipQueryPending = false } },
			jump = jump,
		)
	}

	@Composable
	private fun LibraryOverlays(anchors: LibraryOverlayAnchors, chips: LibraryChipState) {
		when (val open = overlay.value) {
			LibraryOverlay.Sort -> {
				val choices = viewModel.sortChoices
				LibraryChoiceMenu(
					entries = sortMenuEntries(choices, chips.sort, { getString(it.nameRes) }) { getString(it.directionRes) },
					// Below the chip that opened it, as the genre choice
					anchor = anchors.sortChip,
					onPick = { index -> changeQuery { viewModel.setSort(choices[index]) } },
					onClose = { closeOverlay(LibraryChipId.SORT) },
					hint = getString(R.string.sort_reverse_hint),
				)
			}

			is LibraryOverlay.Genre -> LibraryChoiceMenu(
				entries = open.offer.entries,
				anchor = anchors.genreChip,
				onPick = { index -> changeQuery { viewModel.setGenre(open.offer.genreFor(index)) } },
				onClose = { closeOverlay(LibraryChipId.GENRE) },
			)

			is LibraryOverlay.Filter -> FilterMenu(open, anchors, chips)

			is LibraryOverlay.Decades -> LibraryChoiceMenu(
				entries = listOf(LibraryChoice(getString(R.string.filter_decade_all), chips.decade == null)) +
					open.decades.map { LibraryChoice(getString(R.string.filter_decade_of, it), it == chips.decade) },
				anchor = anchors.filterChip,
				onPick = { index -> changeQuery { viewModel.setDecade(open.decades.getOrNull(index - 1)) } },
				onClose = { overlay.value = LibraryOverlay.Filter(LibraryFilter.DECADE) },
			)

			is LibraryOverlay.Studios -> LibraryChoiceMenu(
				entries = listOf(LibraryChoice(getString(R.string.filter_studio_all), chips.studio == null)) +
					open.studios.map { LibraryChoice(it.name, it.id == chips.studio?.id) },
				anchor = anchors.filterChip,
				onPick = { index -> changeQuery { viewModel.setStudio(open.studios.getOrNull(index - 1)) } },
				onClose = { overlay.value = LibraryOverlay.Filter(LibraryFilter.STUDIO) },
			)

			LibraryOverlay.Letters -> LetterPicker(
				anchor = anchors.chipRow,
				// The picker sets the letter, a second pick of the active one keeps it (the letter bar only jumps)
				onLetter = { start -> if (start != viewModel.chips.value.activeLetter) changeQuery { viewModel.setLetter(start) } },
				onClose = { closeOverlay(LibraryChipId.LETTERS) },
			)

			is LibraryOverlay.Surprise -> SurpriseDialog(
				item = open.item,
				onPlay = {
					closeSurprise()
					playbackHelper.retrieveAndPlay(open.item.id, false, activity)
				},
				onAnother = { surprise() },
				onDetails = {
					closeSurprise()
					navigationRepository.navigate(Destinations.itemDetails(open.item.id))
				},
				onClose = ::closeSurprise,
			)

			null -> Unit
		}

		// Composed while the library is open, so its own back stack stays between two openings as on the old grid
		folder.displayPreferencesId?.let { displayPreferencesId ->
			LibrarySettingsOverlay(
				visible = settingsOpen.value,
				itemId = folder.id,
				displayPreferencesId = displayPreferencesId,
				onDismiss = {
					settingsOpen.value = false
					// Image type, size or direction may have changed: the grid takes its new shape without a new query
					refreshLayout()
					chipFocus.value = ChipFocusRequest(LibraryChipId.SETTINGS, dialog = true)
				},
			)
		}

		// Back to the chip that opened the popover or dialog, once its window is gone
		val request = chipFocus.value
		LaunchedEffect(request) {
			if (request == null) return@LaunchedEffect
			withFrameNanos { }
			anchors.restoreChipFocus(request.chip)
			if (request.dialog) {
				delay(DIALOG_GONE_MS)
				anchors.restoreChipFocus(request.chip)
			}
			if (chipFocus.value === request) chipFocus.value = null
		}
	}

	/** What is behind the filter chip. It stays open, so more than one can be set; the lists lead back to it. */
	@Composable
	private fun FilterMenu(open: LibraryOverlay.Filter, anchors: LibraryOverlayAnchors, chips: LibraryChipState) {
		val entries = filters.map { filter ->
			when (filter) {
				LibraryFilter.DECADE -> LibraryChoice(
					label = getString(R.string.filter_decade),
					checked = false,
					detail = chips.decade?.let { getString(R.string.filter_decade_of, it) } ?: getString(R.string.filter_all),
					icon = R.drawable.ic_calendar,
				)

				LibraryFilter.UHD -> LibraryChoice(
					label = getString(R.string.filter_uhd),
					checked = false,
					detail = getString(if (chips.uhd) R.string.player_on else R.string.player_off),
					icon = R.drawable.ic_select_quality,
				)

				LibraryFilter.STUDIO -> LibraryChoice(
					label = getString(R.string.filter_studio),
					checked = false,
					detail = chips.studio?.name ?: getString(R.string.filter_all),
					icon = R.drawable.ic_clapperboard,
				)
			}
		}
		val reset = LibraryChoice(getString(R.string.filter_reset), checked = false, icon = R.drawable.ic_delete, divided = true)
		LibraryChoiceMenu(
			entries = if (chips.extraFilters > 0) entries + reset else entries,
			anchor = anchors.filterChip,
			onPick = { index ->
				when (filters.getOrNull(index)) {
					LibraryFilter.DECADE -> openFilter { types -> loadLibraryDecades(api, folder, types).takeIf { it.isNotEmpty() }?.let(LibraryOverlay::Decades) }
					LibraryFilter.UHD -> changeQuery { viewModel.toggleUhd() }
					LibraryFilter.STUDIO -> openFilter { types -> loadLibraryStudios(api, folder, types).takeIf { it.isNotEmpty() }?.let(LibraryOverlay::Studios) }
					// Its line goes away with the filters, and the focus with it
					null -> {
						changeQuery { viewModel.clearExtraFilters() }
						closeFilter()
					}
				}
			},
			onClose = ::closeFilter,
			staysOpen = true,
			start = filters.indexOf(open.start).coerceAtLeast(0),
		)
	}

	private fun closeFilter() {
		filterJob?.cancel()
		closeOverlay(LibraryChipId.FILTER)
	}

	/** The list of one filter, loaded anew with every press like the genres. */
	private fun openFilter(load: suspend (types: Collection<BaseItemKind>) -> LibraryOverlay?) {
		if (filterJob?.isActive == true) return
		filterJob = shown.lifecycleScope.launch {
			val list = try {
				load(libraryItemsRequest(folder, viewModel.query.value).includeItemTypes.orEmpty())
			} catch (error: ApiClientException) {
				Timber.w(error, "Unable to load a filter")
				Toast.makeText(context, R.string.server_connection_failed, Toast.LENGTH_SHORT).show()
				return@launch
			}
			if (list != null) overlay.value = list
			else Toast.makeText(context, R.string.filter_nothing, Toast.LENGTH_SHORT).show()
		}
	}

	private fun closeOverlay(chip: LibraryChipId) {
		overlay.value = null
		chipFocus.value = ChipFocusRequest(chip, dialog = false)
	}

	private val actions = LibraryActions(
		onClick = { index -> open(index) },
		onMenu = { index, anchor -> menus.onMenu(entry(index)?.row, anchor) },
		onPlay = { index, anchor -> menus.onPlay(entry(index)?.row, anchor) },
		takesPlay = { index -> menus.takesPlay(entry(index)?.row) },
		onFocused = { index -> onFocused(index) },
		onMoreAtEnd = { viewModel.loadMoreAtEnd() },
		onSort = { overlay.value = LibraryOverlay.Sort },
		onUnwatched = { changeQuery { viewModel.toggleUnwatched() } },
		onFavorites = { changeQuery { viewModel.toggleFavorites() } },
		onGenre = { openGenres() },
		onFilter = { overlay.value = LibraryOverlay.Filter() },
		onJump = { overlay.value = LibraryOverlay.Letters },
		onSurprise = {
			surprisePicker.reset()
			surprise()
		},
		onSettings = { settingsOpen.value = true },
		// The letter bar goes to the first title with the letter and filters nothing (the A–Z chip filters); the cards the
		// grid will show around it are asked for first
		onLetter = { letter ->
			viewModel.jumpToLetter(letter, getString(R.string.byletter_letters)) { index, total ->
				layout.value?.geometry?.jumpWindow(index, total)
			}
		},
		onJumpHandled = { jump -> viewModel.onJumpHandled(jump) },
	)

	private fun onFocused(index: Int) {
		focusedIndex.intValue = index
		viewModel.onFocused(index)
		viewModel.focusedKey?.let { key -> focusMemory.list.anchor = FocusAnchor(key, index) }
	}

	private fun showSelection(selection: LibrarySelection) {
		val entry = selection.entry
		if (!selection.settled) {
			// While moving on only the short name; the info row waits until the selection rests
			val title = if (entry != null) entry.row.getName(context).orEmpty() else header.value.title
			header.value = LibraryHeader(title, null)
			return
		}
		if (entry == null) {
			header.value = LibraryHeader(folder.name.orEmpty(), null)
			backgroundService.clearBackgrounds()
			return
		}
		if (HomeBackdrop.isLibraryEnabled(userPreferences, folder.id)) backgroundService.setBackground(entry.item)
		else backgroundService.clearBackgrounds()
		val item = entry.item
		itemAhead.onRest(item)
		header.value = LibraryHeader(entry.row.getFullName(context).orEmpty(), item) {
			headerMedia.value?.takeIf { it.itemId == item.id }?.source ?: item.mediaSources?.firstOrNull()
		}
	}

	private fun open(index: Int) {
		val entry = entry(index) ?: return
		// Music plays the loaded items from here on, photos follow the sort order of the grid
		val launchContext = viewModel.launchContext(index) ?: return
		itemLauncher.launch(entry.row, launchContext, context, shown)
	}

	private fun entry(index: Int) = viewModel.page.value.entries.getOrNull(index)

	/**
	 * Runs a change of sorting or filters from the chips; a new query starts the grid at its first card, while the focus
	 * stays on the chip (down leads to that card).
	 */
	private fun changeQuery(change: () -> Unit) {
		val before = viewModel.query.value
		change()
		if (viewModel.query.value == before) return
		focusedIndex.intValue = -1
		focusMemory.list.clear()
		chipQueryPending = true
	}

	// The genres of the library, loaded anew with every press (the old grid did the same)
	private fun openGenres() {
		if (genreJob?.isActive == true) return
		genreJob = shown.lifecycleScope.launch {
			val genres = loadLibraryGenres(api, folder.id)
			val offer = libraryGenreOffer(genres, viewModel.chips.value.genre, getString(R.string.genre_filter_all))
			when (offer) {
				is LibraryGenreOffer.None -> Toast.makeText(context, offer.message, Toast.LENGTH_SHORT).show()
				is LibraryGenreOffer.Menu -> overlay.value = LibraryOverlay.Genre(offer)
			}
		}
	}

	/** Without the next film that may still be on its way: it would open the dialog again. */
	private fun closeSurprise() {
		surpriseJob?.cancel()
		closeOverlay(LibraryChipId.SURPRISE)
	}

	/** Shows a random unwatched film that fits the filters; the one before stays until the next is there. */
	private fun surprise() {
		if (surpriseJob?.isActive == true) return
		val before = overlay.value
		val query = viewModel.query.value
		surpriseJob = shown.lifecycleScope.launch {
			try {
				val item = surprisePicker.next(query)
				// The user went on to a menu, the settings or other filters meanwhile
				if (overlay.value !== before || menus.open != null || settingsOpen.value || viewModel.query.value != query) return@launch
				if (item != null) overlay.value = LibraryOverlay.Surprise(item)
				else Toast.makeText(context, R.string.surprise_none, Toast.LENGTH_LONG).show()
			} catch (error: ApiClientException) {
				Timber.w(error, "Unable to load a random film")
				Toast.makeText(context, R.string.msg_cannot_play_time, Toast.LENGTH_LONG).show()
			}
		}
	}

	/**
	 * Reads the layout's preferences again, after the settings dialog and coming back (the settings pages may have
	 * changed them, also "apply to all libraries"), together with the user preferences of the cards. Read from memory
	 * at once: the store holds a changed value before its save goes to the server, and a slow save never holds the
	 * grid in its old shape. Nothing before the first layout.
	 */
	private fun refreshLayout() {
		val before = layoutSettings ?: return
		val settings = settingsAccess.current(viewModel.preferencesId) ?: before
		layoutSettings = settings
		applyLayout(settings)
	}

	/**
	 * Works out the grid's shape and the cards' style from [settings] and the user preferences. A new shape gets a new
	 * grid state and prefetch; new card values build the cards again from the loaded items, without a new query, and the
	 * first call starts the grid. Focus and position stay (FocusMemory).
	 */
	private fun applyLayout(settings: LibrarySettings) {
		val geometry = calculateGeometry(settings)
		val cards = CardKey(
			imageType = settings.imageType,
			cardHeightDp = geometry.cardHeightDp,
			cellAspect = geometry.aspectRatio.toFloat(),
			settings = CardSettings(Density(resources.displayMetrics.density, resources.configuration.fontScale), userPreferences),
			titles = settings.titles,
			titleDp = geometry.titleDp,
		)
		val current = layout.value
		if (current != null && current.geometry == geometry && current.cards == cards) return

		if (current == null || current.cards != cards) viewModel.updateLayout(cardFactory(cards))
		// The position the grid really has now: the memory holds the one from its last change of items, which may be far
		// from the focused card (the old grid saves it only once it is gone, after the new one started)
		if (current != null && current.geometry != geometry) shownGrid?.let { state ->
			val keys = viewModel.page.value.entries.anchorKeys { it.model.key }
			focusMemory.list.savePosition(ScrollPosition(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset), keys)
			positionShape = current.geometry
		}
		// The other direction is another lazy grid: the old one and the lines it built ahead go away with the next
		// composition, so they are only forgotten here (releasing them from the detached grid would throw)
		if (current != null && current.geometry.vertical != geometry.vertical) current.prefetch.forgetDisposed()
		val prefetch = if (current != null && current.geometry == geometry) current.prefetch else linePrefetch(geometry)
		layout.value = GridLayout(geometry, prefetch, cards)
	}

	private fun cardFactory(cards: CardKey): LibraryEntryFactory {
		val factory = CardModelFactory(
			context = context.applicationContext,
			api = api,
			settings = cards.settings,
		)
		val style = CardListStyle(
			imageType = cards.imageType,
			staticHeight = cards.cardHeightDp,
			uniformAspect = true,
			showInfo = false,
			cellAspect = cards.cellAspect,
			titles = cards.titles,
			titleHeight = cards.titleDp,
		)
		return cardLibraryEntryFactory(factory, style)
	}

	// Our own prefetch: the next lines in the direction the selection moves, one more line only as covers on the disk
	private fun linePrefetch(geometry: LibraryGridGeometry) = LinePrefetch(
		lines = geometry.lines,
		onImageLine = { indices, forward -> prefetchImages(indices, forward) },
		onImageLineReset = { imagePrefetcher?.cancel() },
	)

	// Main thread, inside the grid's layout: only cut the list and hand it on
	private fun prefetchImages(indices: IntRange, forward: Boolean) {
		val page = viewModel.page.value
		val first = indices.first.coerceAtLeast(0)
		val end = minOf(indices.last + 1, page.entries.size)
		if (first >= end) return
		val models = page.entries.subList(first, end).map { it.model }
		imagePrefetcher?.prefetch(models, page.generation, forward)
		decodePlaceholdersAhead(models)
	}

	// The lines around the target, where the grid lands with the target's line in the middle (jumpWindow)
	private fun prefetchJump(preview: LibraryJumpPreview?) {
		val prefetcher = jumpPrefetcher ?: return
		val page = viewModel.page.value
		if (preview == null || preview.generation != page.generation) {
			prefetcher.cancel()
			jumpPrefetchId = -1
			return
		}
		// Covers asked for already are not asked for again (CardImagePrefetcher), so a jump only cancels another one
		if (preview.id != jumpPrefetchId) {
			prefetcher.cancel()
			jumpPrefetchId = preview.id
		}
		val geometry = layout.value?.geometry ?: return
		val cards = preview.cardsIn(geometry.jumpWindow(preview.index, page.total), page.entries)
		if (cards.isEmpty()) return
		val models = cards.map { it.model }
		prefetcher.prefetch(models, preview.generation, forward = true)
		decodePlaceholdersAhead(models)
	}

	/*
	 * Cards loaded in the background come without their BlurHash placeholders: decoded here off the main thread for the
	 * cards about to be shown (the line ahead, where a jump lands), so they have them when they are composed. Those
	 * decoded already are only looked up.
	 */
	private fun decodePlaceholdersAhead(models: List<CardModel>) {
		if (models.none { it.blurHash != null }) return
		lifecycleScope.launch(Dispatchers.Default) { decodePlaceholders(models) }
	}

	private fun statusText(chips: LibraryChipState): String {
		val parts = buildList {
			if (chips.unwatched == true) add(getString(R.string.lbl_unwatched))
			if (chips.favorites) add(getString(R.string.lbl_favorites))
			chips.decade?.let { add(getString(R.string.filter_decade_of, it)) }
			if (chips.uhd) add("4K")
			chips.studio?.let { add(it.name) }
			if (isEmpty()) add(getString(R.string.lbl_all_items))
			chips.genre?.let { add(getString(R.string.genre_filter_status, it)) }
		}
		val text = StringBuilder(getString(R.string.lbl_showing)).append(' ').append(parts.joinToString(" "))
		chips.activeLetter?.let { text.append(' ').append(getString(R.string.lbl_starting_with)).append(' ').append(it) }
		text.append(' ').append(getString(R.string.lbl_from)).append(" '").append(folder.name.orEmpty()).append("' ")
		text.append(getString(R.string.lbl_sorted_by)).append(' ')
		text.append(getString(chips.sort.nameRes))
		return text.toString()
	}

	private fun calculateGeometry(settings: LibrarySettings): LibraryGridGeometry {
		val density = resources.displayMetrics.density
		val widthPx = UiScale.windowWidthPx(context)
		val vertical = settings.gridDirection == GridDirection.VERTICAL
		val imageType = settings.imageType
		val size = settings.posterSize
		val lines = if (vertical) LibraryGridGeometryCalculator.defaultColumns(size, imageType)
		else LibraryGridGeometryCalculator.defaultRows(size, imageType)
		val square = folder.type in squarePosterTypes ||
			(folder.type == BaseItemKind.COLLECTION_FOLDER && folder.collectionType == CollectionType.MUSIC)

		return LibraryGridGeometryCalculator.calculate(
			vertical = vertical,
			lines = UiScale.scaleCount(context, lines),
			posterScale = settings.posterScale,
			imageType = imageType,
			squarePosters = square,
			gapDp = userPreferences[UserPreferences.coverSpacing],
			focusScale = motionSettings.motion.value.cardZoom / 100.0,
			gridWidthDp = Math.round(widthPx / density),
			gridHeightDp = Math.round(UiScale.windowHeightPx(context) / density - GRID_CHROME_DP),
			gridWidthPx = widthPx,
			density = density,
			titleDp = if (settings.titles == CardTitles.ALWAYS) titleBelowDp(resources.configuration.fontScale) else 0,
		)
	}
}
