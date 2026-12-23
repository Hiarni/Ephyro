package org.jellyfin.androidtv.ui.tv.browse

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.fragment.compose.content
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.Extras
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.home.HomeBackdrop
import org.jellyfin.androidtv.ui.itemhandling.GridButtonBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.loadWhileStarted
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.tv.card.ProvideCardEnvironment
import org.jellyfin.androidtv.ui.tv.rows.RowSelection
import org.jellyfin.androidtv.ui.tv.rows.RowsMessage
import org.jellyfin.androidtv.ui.tv.rows.ToolbarFocus
import org.jellyfin.androidtv.ui.tv.rows.TvColumnRow
import org.jellyfin.androidtv.ui.tv.rows.TvRows
import org.jellyfin.androidtv.ui.tv.rows.TvRowsFragment
import org.jellyfin.androidtv.ui.tv.rows.TvRowsState
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.core.parameter.parametersOf
import timber.log.Timber
import java.util.UUID

private const val SHUFFLED_SONGS = 50

/** Keeps the texts and the frame of the focused card off the title of the next row. */
private val RowGap = 12.dp

/** The overviews: start pages of libraries, collections, folders, genres, letters, suggestions, recordings. */
class TvBrowseFragment : TvRowsFragment() {
	private val api by inject<ApiClient>()
	private val navigationRepository by inject<NavigationRepository>()
	private val mediaManager by inject<MediaManager>()

	private val page by lazy { BrowsePage.valueOf(requireNotNull(requireArguments().getString(EXTRA_PAGE))) }
	private val folder by lazy {
		requireArguments().getString(Extras.Folder)?.let { Json.decodeFromString(BaseItemDto.serializer(), it) }
	}
	private val includeType by lazy { requireArguments().getString(Extras.IncludeType) }
	private val viewModel: BrowseRowsViewModel by viewModel {
		parametersOf(BrowseArguments(page, folder, includeType, getString(R.string.byletter_letters)))
	}
	private val rowsState by lazy { TvRowsState(focusMemory.list, focusMemory.rows) }
	private var buttonJob: Job? = null

	/** What the random button picks from. */
	private val itemKind
		get() = when (folder?.collectionType) {
			CollectionType.MOVIES -> BaseItemKind.MOVIE
			CollectionType.TVSHOWS -> BaseItemKind.SERIES
			CollectionType.MUSIC -> BaseItemKind.MUSIC_ALBUM
			else -> null
		}

	/** These have their texts below the cards, the others in the header. */
	private val headerDetails get() = page != BrowsePage.GENRES && page != BrowsePage.LETTERS

	override val rows: List<TvColumnRow> get() = viewModel.column.value
	override val selector get() = viewModel.selector

	override fun createCards(density: Density, lightMode: Boolean) =
		viewModel.setFactory(CardBrowseRowFactory(requireContext(), api, density, lightMode))

	override fun onItemChanged(id: UUID) = viewModel.onItemChanged(id)

	override fun showBackdrop(selection: RowSelection) = super.showBackdrop(
		if (HomeBackdrop.isLibraryEnabled(userPreferences, folder?.id)) selection else RowSelection.None
	)

	override fun onResume() {
		super.onResume()
		viewModel.onResumed()
	}

	override fun onPause() {
		super.onPause()
		viewModel.onPaused()
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
		JellyfinTheme { Browse() }
	}

	@Composable
	private fun Browse() {
		val headerFocus = remember { ToolbarFocus() }
		val rows by viewModel.column.collectAsState()
		val status by viewModel.status.collectAsState()
		val onlyButtons by viewModel.onlyButtons.collectAsState()

		Column {
			val selection = viewModel.selector.selection.collectAsState()
			BrowseHeader(
				title = title(onlyButtons),
				item = { selection.value?.entry?.row?.takeUnless { it is GridButtonBaseRowItem } },
				details = headerDetails,
				headerFocus = headerFocus.activeButton,
				downFocus = rowsState.focusRequester,
				modifier = remember { headerFocus.modifier { viewModel.column.value.isEmpty() } },
			)
			Box(
				modifier = Modifier
					.fillMaxSize()
					// Up from the first row goes to the home button, wherever the card is
					.focusProperties { onExit = { if (requestedFocusDirection == FocusDirection.Up) headerFocus.request() } }
					.focusGroup()
			) {
				ProvideCardEnvironment {
					TvRows(
						rows = rows,
						state = rowsState,
						gap = gap.intValue,
						actions = actions,
						menus = menus,
						fallbackFocus = headerFocus::request,
						modifier = Modifier.fillMaxSize(),
						takeFocus = !headerFocus.used,
						rowGap = RowGap,
					)
				}
				if (rows.isEmpty()) RowsMessage(status, headerFocus)
			}
		}
	}

	private fun title(onlyButtons: Boolean): String = when (page) {
		BrowsePage.RECORDINGS -> getString(if (onlyButtons) R.string.lbl_no_recordings else R.string.lbl_recorded_tv)
		BrowsePage.SCHEDULE -> getString(R.string.lbl_schedule)
		BrowsePage.SERIES_RECORDINGS -> getString(R.string.lbl_series_recordings)
		else -> folder?.name.orEmpty()
	}

	@Suppress("CyclomaticComplexMethod")
	override fun onButton(button: GridButton): Boolean {
		val folder = folder ?: return false
		val kind = itemKind
		when (BrowseButton.of(button.id)) {
			BrowseButton.GRID -> navigationRepository.navigate(Destinations.libraryBrowser(folder, null))
			// Every list of the music library keeps its sorting and view under an id of its own
			BrowseButton.ALBUMS -> navigationRepository.navigate(Destinations.libraryBrowser(folder.withPreferences("AL"), null))
			BrowseButton.ALBUM_ARTISTS ->
				navigationRepository.navigate(Destinations.libraryBrowser(folder.withPreferences("AR"), "AlbumArtist"))

			BrowseButton.ARTISTS -> navigationRepository.navigate(Destinations.libraryBrowser(folder.withPreferences("AR"), "Artist"))
			BrowseButton.BY_LETTER -> if (kind != null) navigationRepository.navigate(Destinations.libraryByLetter(folder, kind.serialName))
			BrowseButton.GENRES -> if (kind != null) navigationRepository.navigate(Destinations.libraryByGenres(folder, kind.serialName))
			BrowseButton.SUGGESTED -> navigationRepository.navigate(Destinations.librarySuggestions(folder))
			BrowseButton.FAVORITE_SONGS -> navigationRepository.navigate(Destinations.musicFavorites(folder.id))
			BrowseButton.RANDOM -> if (kind != null) loadRandom(folder, kind, 1) { items -> openRandom(items.first()) }
			BrowseButton.SHUFFLE_SONGS -> loadRandom(folder, BaseItemKind.AUDIO, SHUFFLED_SONGS) { songs ->
				mediaManager.clearAudioQueue()
				mediaManager.addToAudioQueue(songs)
				navigationRepository.navigate(Destinations.nowPlaying)
			}

			// The live TV ones
			else -> return false
		}
		return true
	}

	private fun BaseItemDto.withPreferences(suffix: String) = copy(displayPreferencesId = "$id$suffix")

	private fun openRandom(item: BaseItemDto) = navigationRepository.navigate(
		if (item.type == BaseItemKind.MUSIC_ALBUM) Destinations.itemList(item.id) else Destinations.itemDetails(item.id)
	)

	/** Pressing again while it loads starts over; leaving the screen ends it. */
	private fun loadRandom(folder: BaseItemDto, kind: BaseItemKind, count: Int, then: (List<BaseItemDto>) -> Unit) {
		buttonJob?.cancel()
		buttonJob = viewLifecycleOwner.lifecycleScope.launch {
			loadWhileStarted(viewLifecycleOwner.lifecycle) { randomItems(folder, kind, count) }?.let(then)
		}
	}

	/** Null when there are none or the server does not answer. */
	private suspend fun randomItems(folder: BaseItemDto, kind: BaseItemKind, count: Int): List<BaseItemDto>? = try {
		withContext(Dispatchers.IO) {
			api.itemsApi.getItems(
				parentId = folder.id,
				includeItemTypes = setOf(kind),
				recursive = true,
				sortBy = setOf(ItemSortBy.RANDOM),
				limit = count,
			).content.items
		}.takeIf { it.isNotEmpty() }
	} catch (error: CancellationException) {
		throw error
	} catch (error: ApiClientException) {
		Timber.w(error, "Unable to load random items")
		null
	}

	companion object {
		const val EXTRA_PAGE = "page"
	}
}

/** What the screen was opened with. */
class BrowseArguments(val page: BrowsePage, val folder: BaseItemDto?, val includeType: String?, val letters: String)
