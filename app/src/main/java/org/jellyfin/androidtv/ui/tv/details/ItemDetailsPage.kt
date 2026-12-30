package org.jellyfin.androidtv.ui.tv.details

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.repository.ExternalAppRepository
import org.jellyfin.androidtv.data.repository.ExternalPlayer
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.ClockBehavior
import org.jellyfin.androidtv.ui.InteractionTrackerViewModel
import org.jellyfin.androidtv.ui.composable.modifier.drawFade
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.canShuffleUnwatched
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.page.PageHost
import org.jellyfin.androidtv.ui.playback.ChosenTracks
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.playback.PlaybackLauncher
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowsViewModel
import org.jellyfin.androidtv.ui.tv.browse.CardBrowseRowFactory
import org.jellyfin.androidtv.ui.tv.card.CardSettings
import org.jellyfin.androidtv.ui.tv.card.ProvideCardEnvironment
import org.jellyfin.androidtv.ui.tv.focus.FocusAnchor
import org.jellyfin.androidtv.ui.tv.focus.anchorKeys
import org.jellyfin.androidtv.ui.tv.focus.rememberFocusAnchorHost
import org.jellyfin.androidtv.ui.tv.header.TvHeaderBar
import org.jellyfin.androidtv.ui.tv.library.LibraryChoice
import org.jellyfin.androidtv.ui.tv.library.LibraryChoiceMenu
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import org.jellyfin.androidtv.ui.tv.rows.ItemRow
import org.jellyfin.androidtv.ui.tv.rows.RowSelection
import org.jellyfin.androidtv.ui.tv.rows.SELECTION_SETTLE_MS
import org.jellyfin.androidtv.ui.tv.rows.ToolbarFocus
import org.jellyfin.androidtv.ui.tv.rows.TvColumnRow
import org.jellyfin.androidtv.ui.tv.rows.TvRows
import org.jellyfin.androidtv.ui.tv.rows.TvRowsPage
import org.jellyfin.androidtv.ui.tv.rows.TvRowsState
import org.jellyfin.androidtv.util.ImageHelper
import org.jellyfin.androidtv.util.MarkdownRenderer
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.Utils
import org.jellyfin.androidtv.util.apiclient.Response
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.isSpoiler
import org.jellyfin.androidtv.util.sdk.TrailerUtils
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.androidtv.util.sdk.compat.canResume
import org.jellyfin.androidtv.util.sdk.getDisplayName
import org.jellyfin.androidtv.util.spoilerFreeImage
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import org.koin.core.component.inject
import org.koin.core.parameter.parametersOf
import org.koin.core.qualifier.named
import timber.log.Timber
import java.time.LocalDateTime
import java.util.UUID
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private const val DIM_MS = 250
private const val BAR_FADE_MS = 200
private const val LOGO_WIDTH = 600
private const val POSTER_HEIGHT = 200
private const val POSTER_HEIGHT_WIDE = 160
private const val POSTER_HEIGHT_PERSON = 300

/** What lies over the page. */
private sealed interface DetailOverlay {
	data object Versions : DetailOverlay
	data object More : DetailOverlay
	data object Tracks : DetailOverlay
	data object Shuffle : DetailOverlay
	data object Summary : DetailOverlay
	data class Delete(val item: BaseItemDto) : DetailOverlay

	/** From the page of a broadcast. */
	data class CancelRecordings(val timer: String) : DetailOverlay

	/** From the page of the series recording. */
	data object CancelSeries : DetailOverlay
	data class Options(val timer: SeriesTimerInfoDto) : DetailOverlay
}

/** The page of a film, series, season, episode, person, artist, broadcast or series recording. */
@Suppress("TooManyFunctions")
class ItemDetailsPage(host: PageHost, private val arguments: DetailArguments) : TvRowsPage(host) {
	private val api by inject<ApiClient>()
	private val navigationRepository by inject<NavigationRepository>()
	private val mediaManager by inject<MediaManager>()
	private val playbackHelper by inject<PlaybackHelper>()
	private val playbackLauncher by inject<PlaybackLauncher>()
	private val dataRefreshService by inject<DataRefreshService>()
	private val interactionTracker by inject<InteractionTrackerViewModel>()
	private val userRepository by inject<UserRepository>()
	private val externalApps by inject<ExternalAppRepository>()
	private val imageHelper by inject<ImageHelper>()
	private val markdown by inject<MarkdownRenderer>()

	private val model: ItemDetailsViewModel by viewModel { parametersOf(arguments) }
	private val rowsModel: BrowseRowsViewModel by viewModel(named(DETAIL_ROWS))
	private val rowsState by lazy { TvRowsState(focusMemory.list, focusMemory.rows) }

	/** Everything the settings decide on this page, read again when they close. */
	private val settings = MutableStateFlow<Settings?>(null)
	private var overlay by mutableStateOf<DetailOverlay?>(null)

	/** For the title the page shows, until it is left. */
	private val tracks by lazy { ChosenTracks(dataRefreshService::lastPlayback) }
	private val anchors = DetailAnchors()

	/** Counts up when the button to go on with takes the focus. */
	private val focusPlayback = mutableIntStateOf(0)

	/** Counts up when it only takes the focus from the play button. */
	private val offerResume = mutableIntStateOf(0)

	/** The header had the focus: from then on it is the user's. */
	private var headerFocused = false

	private data class Settings(
		val rows: DetailRowSettings,
		val technical: Boolean,
		val showEnd: Boolean,
		val preroll: Duration,
		val trailerPlayer: String,
		val hideSpoilers: Boolean,
		val buttons: DetailLayout,
		val episodeStarts: Boolean,
		val players: List<ExternalPlayer>,
		val playsExternal: Boolean,
	)

	/** The tabs of a series; null on every other page and as long as its seasons are not known. */
	private val tabs = MutableStateFlow<DetailTabs?>(null)
	private var tabJob: Job? = null

	/** The rows loaded so far: seasons once open stay. */
	private var askedRows: Set<String> = emptySet()

	/** The episode each season was made to start with, by the key of its row. */
	private val placedEpisodes = HashMap<String, Any>()

	override val rows: List<TvColumnRow> get() = rowsModel.column.value
	override val selector get() = rowsModel.selector

	private fun readSettings(): Settings {
		val clock = userPreferences[UserPreferences.clockBehavior]
		return Settings(
			rows = DetailRowSettings(
				cast = userPreferences[UserPreferences.castEnabled],
				castSize = userPreferences[UserPreferences.castSize],
				castRound = userPreferences[UserPreferences.castRound],
				chapters = userPreferences[UserPreferences.chaptersEnabled],
				chapterSize = userPreferences[UserPreferences.chapterSize],
				similarSize = userPreferences[UserPreferences.similarSize],
				layout = DetailLayout.rows(userPreferences),
			),
			technical = userPreferences[UserPreferences.techDetailsEnabled],
			showEnd = clock == ClockBehavior.ALWAYS || clock == ClockBehavior.IN_MENUS,
			preroll = (userPreferences[UserPreferences.resumeSubtractDuration].toIntOrNull() ?: 0).seconds,
			trailerPlayer = userPreferences[UserPreferences.trailerPlayer],
			hideSpoilers = userPreferences[UserPreferences.hideSpoilers],
			buttons = DetailLayout.buttons(userPreferences),
			episodeStarts = userPreferences[UserPreferences.episodeStarts],
			players = externalApps.getOtherPlayers(context),
			playsExternal = externalApps.getCurrentExternalPlayerApp(context) != null,
		)
	}

	override fun createCards(settings: CardSettings) =
		rowsModel.setFactory(CardBrowseRowFactory(context, api, settings))

	override fun onItemChanged(id: UUID) {
		model.onItemChanged(id)
		rowsModel.onItemChanged(id)
		// A season marked in its menu changes all its episodes
		if (tabs.value?.all?.any { it.season?.id == id } == true) rowsModel.reload(SEASON_ROW + id)
	}

	override fun onSettingsClosed() {
		settings.value = readSettings()
		// The backdrop has its switch there
		model.state.value?.let(::showBackdrop)
	}

	/** The backdrop belongs to the title, whatever has the focus. */
	override fun showBackdrop(selection: RowSelection) = Unit

	private fun showBackdrop(state: DetailState) = backgroundService.setBackground(state.title, sharp = true, vivid = true)

	override fun onCreate() {
		super.onCreate()
		settings.value = readSettings()

		lifecycleScope.launch {
			combine(
				model.state.filterNotNull(), model.schedule, settings.filterNotNull(), model.chosenTab,
			) { state, schedule, settings, chosen ->
				val isSeries = state.seriesTimer == null && state.title.type == BaseItemKind.SERIES
				val tabs = if (isSeries) tabs(state, settings, chosen) else null
				tabs to when {
					isSeries -> tabs?.loadOrder(askedRows).orEmpty()
					state.seriesTimer != null -> schedule
					else -> DetailRows.of(state.title, settings.rows)
				}
			}.distinctUntilChanged().collect { (tabs, specs) ->
				this@ItemDetailsPage.tabs.value = tabs
				askedRows = specs.mapTo(HashSet()) { it.key }
				rowsModel.setRows(specs)
			}
		}
		lifecycleScope.launch {
			combine(rowsModel.column, tabs, model.state) { _, _, _ -> }.collect { placeEpisodes() }
		}
		lifecycleScope.launch {
			repeatOnLifecycle(Lifecycle.State.RESUMED) {
				model.state.filterNotNull().distinctUntilChanged { old, new -> old.title.id == new.title.id }.collect(::showBackdrop)
			}
		}
		lifecycleScope.launch {
			// Again after a return from the player
			repeatOnLifecycle(Lifecycle.State.RESUMED) {
				model.state.filterNotNull().map { it.item }
					// Watched to its end it starts from the beginning again, with intros
					.distinctUntilChangedBy { it.id to it.userData?.playbackPositionTicks }
					.collect { playbackHelper.prepare(context, it) }
			}
		}
		lifecycleScope.launch {
			repeatOnLifecycle(Lifecycle.State.STARTED) { model.events.collect(::onEvent) }
		}
	}

	private fun tabs(state: DetailState, settings: Settings, chosen: String?): DetailTabs? {
		val seasons = state.seasonList ?: return null
		return DetailTabs.of(DetailRows.of(state.title, settings.rows, seasons), seasons, chosen, state.nextUp)
	}

	/** Lets the seasons start with the episode to go on with, unless the user moved in them. */
	private fun placeEpisodes() {
		val nextUp = model.state.value?.nextUp?.id
		for (row in rows) {
			if (row !is ItemRow || !row.key.startsWith(SEASON_ROW)) continue
			val memory = focusMemory.rows[row.key]
			val placed = placedEpisodes[row.key]
			val hasFocus = rowsState.focusedRow.intValue > 0 && focusMemory.list.anchor?.key == row.key
			if (hasFocus || (memory.anchor != null && memory.anchor?.key != placed)) continue
			val index = DetailTabs.start(row.entries.map { it.row.baseItem }, nextUp)
			val key = row.entries.getOrNull(index)?.model?.key ?: continue
			if (key == placed) continue
			placedEpisodes[row.key] = key
			memory.startAt(FocusAnchor(key, index))
		}
	}

	/** Back from the player: the page follows the next episode again. */
	private fun followNextEpisode() {
		tabJob?.cancel()
		model.chooseTab(null)
		for (key in rows.map { it.key }.filter { it.startsWith(SEASON_ROW) }) focusMemory.rows[key].anchor = null
		placedEpisodes.clear()
		placeEpisodes()
	}

	override fun startsOnClick(rowKey: String, item: BaseItemDto) =
		settings.value?.episodeStarts == true && rowKey.startsWith(SEASON_ROW) && item.type == BaseItemKind.EPISODE

	private val tabActions = object : DetailTabActions {
		override fun onFocused(tab: DetailTab) {
			selector.onFocused(DETAIL_TABS, null)
			tabJob?.cancel()
			// Not every tab a held key passes
			tabJob = lifecycleScope.launch {
				delay(SELECTION_SETTLE_MS)
				model.chooseTab(tab.key)
			}
		}

		override fun onOpen(tab: DetailTab) {
			tabJob?.cancel()
			model.chooseTab(tab.key)
		}

		override fun onMenu(tab: DetailTab, anchor: TvMenuAnchorSource) = menus.onMenu(tab.season?.let { BaseItemDtoBaseRowItem(it) }, anchor)

		override fun onPlay(tab: DetailTab, anchor: TvMenuAnchorSource) =
			if (tab.season == null) headerActions.onPlay() else menus.onPlay(BaseItemDtoBaseRowItem(tab.season), anchor)
	}

	override fun onResume() {
		super.onResume()
		model.onResumed()
		rowsModel.onResumed()
	}

	override fun onPause() {
		super.onPause()
		tracks.onLeft()
		rowsModel.onPaused()
		model.onPaused()
	}

	private fun onEvent(event: DetailEvent) {
		when (event) {
			DetailEvent.Leave -> navigationRepository.leave()

			is DetailEvent.OpenTrackList -> navigationRepository.navigate(Destinations.itemList(event.id), true)
			is DetailEvent.Message ->
				Toast.makeText(context, getString(event.text, event.argument), Toast.LENGTH_LONG).show()

			DetailEvent.FocusPlayback -> {
				if (rowsState.focusedRow.intValue <= 0) followNextEpisode()
				focusPlayback.intValue++
			}
			DetailEvent.OfferResume -> offerResume.intValue++
			is DetailEvent.Play -> playbackLauncher.launch(context, event.items, 0)
			is DetailEvent.Resume -> resume(event.item, event.player)
			DetailEvent.ReloadRows -> rowsModel.reloadOutdated()
		}
	}

	private fun resume(item: BaseItemDto, player: ExternalPlayer? = null) {
		// The button says how much is left. From the beginning: in the menu of the episode or on its page
		play(item, if (item.canResume) resumePosition(item, preroll) else Duration.ZERO, player = player)
	}

	private val preroll get() = settings.value?.preroll ?: Duration.ZERO

	private fun play(
		item: BaseItemDto,
		position: Duration = Duration.ZERO,
		shuffle: Boolean = false,
		unwatchedOnly: Boolean = false,
		player: ExternalPlayer? = null,
	) {
		val context = context
		val intros = position == Duration.ZERO && item.type == BaseItemKind.MOVIE
		playbackHelper.getItemsToPlay(context, item, intros, shuffle, onItems { items ->
			interactionTracker.notifyStartSession(item, items)
			playbackLauncher.launch(context, items, position.inWholeMilliseconds.toInt(), false, 0, shuffle, player, tracks.current?.takeIf { it.item == item.id })
		}, unwatchedOnly)
	}

	@Suppress("DEPRECATION")
	private fun onItems(block: (List<BaseItemDto>) -> Unit) = object : Response<List<BaseItemDto>>(lifecycle) {
		override fun onResponse(response: List<BaseItemDto>) {
			if (!isActive) return
			if (response.isNotEmpty()) block(response)
			else Toast.makeText(context, R.string.msg_no_playable_items, Toast.LENGTH_LONG).show()
		}

		override fun onError(exception: Exception) {
			Timber.w(exception, "Unable to get the items to play")
			if (isActive) Toast.makeText(context, R.string.msg_cannot_play_time, Toast.LENGTH_LONG).show()
		}
	}

	private fun addToQueue(item: BaseItemDto) {
		if (item.type == BaseItemKind.AUDIO) mediaManager.queueAudioItem(item)
		else playbackHelper.getItemsToPlay(context, item, false, false, onItems(mediaManager::addToAudioQueue))
	}

	private fun playTrailers(item: BaseItemDto) {
		if ((item.localTrailerCount ?: 0) > 0) {
			model.playLocalTrailers()
			return
		}
		try {
			TrailerUtils.getExternalTrailerIntent(context, item)?.let(activity::startActivity)
		} catch (error: ActivityNotFoundException) {
			Timber.w(error, "Unable to open external trailer")
			Toast.makeText(context, R.string.no_player_message, Toast.LENGTH_LONG).show()
		}
	}

	private val headerActions = object : DetailHeaderActions {
		override val takesPlay get() = model.state.value?.let { it.seriesTimer == null && it.item.canPlay() } == true

		override fun onPlay() {
			val state = model.state.value ?: return
			perform(if (DetailActions.canResume(state)) DetailAction.RESUME else DetailAction.PLAY)
		}

		override fun onButton(action: DetailAction) = perform(action)
		override fun onSummary() {
			overlay = DetailOverlay.Summary
		}

		override fun onFocused(action: DetailAction?, index: Int) {
			// The last button is remembered, the summary is not: down from the bar and up from the rows lead to a button
			if (action != null) focusMemory.rows[DETAIL_HEADER].anchor = FocusAnchor(action, index)
			headerFocused = true
			focusMemory.list.anchor = FocusAnchor(DETAIL_HEADER, 0)
			rowsState.focusedRow.intValue = 0
			selector.onFocused(DETAIL_HEADER, null)
		}
	}

	/** Where the big button would start it, in another app. */
	private fun playWith(player: ExternalPlayer) {
		val item = model.state.value?.item ?: return
		if (model.mayHaveGoneOn()) model.resume(player) else resume(item, player)
	}

	@Suppress("CyclomaticComplexMethod")
	private fun perform(action: DetailAction) {
		val state = model.state.value ?: return
		val item = state.item
		when (action) {
			DetailAction.RESUME -> model.resume()
			// The button may be older than the position: it then goes on there instead of losing it
			DetailAction.PLAY -> if (!DetailActions.canResume(state) && model.mayHaveGoneOn()) model.resume() else play(item)
			DetailAction.SHUFFLE -> if (item.canShuffleUnwatched()) overlay = DetailOverlay.Shuffle else play(item, shuffle = true)
			DetailAction.QUEUE -> addToQueue(item)
			DetailAction.INSTANT_MIX -> playbackHelper.playInstantMix(context, item)
			DetailAction.VERSIONS -> overlay = DetailOverlay.Versions
			DetailAction.TRACKS -> overlay = DetailOverlay.Tracks
			// Like the button: another version may not name them
			DetailAction.TRAILER -> playTrailers(state.title)
			DetailAction.RECORD -> model.toggleRecording()
			DetailAction.RECORD_SERIES ->
				state.program?.seriesTimerId.let { if (it == null) model.recordSeries() else overlay = DetailOverlay.CancelRecordings(it) }

			DetailAction.SERIES_SETTINGS -> lifecycleScope.launch {
				model.seriesTimer()?.let { overlay = DetailOverlay.Options(it) }
			}

			DetailAction.WATCHED -> model.togglePlayed()
			DetailAction.FAVORITE -> model.toggleFavorite()
			DetailAction.WATCHLIST -> model.toggleWatchlist()
			DetailAction.PLAYLIST -> menus.choosePlaylist(item, anchors.of(DetailAction.PLAYLIST))
			DetailAction.PREVIOUS_EPISODE -> state.previous?.let { navigationRepository.navigate(Destinations.itemDetails(it)) }
			DetailAction.GO_TO_SERIES -> item.seriesId?.let { navigationRepository.navigate(Destinations.itemDetails(it)) }
			DetailAction.OPEN_ARTIST -> item.albumArtists?.firstOrNull()?.let { navigationRepository.navigate(Destinations.itemDetails(it.id)) }
			DetailAction.DELETE -> overlay = DetailOverlay.Delete(item)
			DetailAction.CANCEL_SERIES -> overlay = DetailOverlay.CancelSeries
			DetailAction.MORE -> overlay = DetailOverlay.More
			DetailAction.PLAY_WITH -> Unit
		}
	}

	@Composable
	override fun Content() {
		val headerFocus = remember { ToolbarFocus() }
		val inRows by remember { derivedStateOf { rowsState.focusedRow.intValue > 0 } }
		val dim = animateFloatAsState(if (inRows) 1f else 0f, tween(DIM_MS))
		val bar = animateFloatAsState(if (inRows) 0f else 1f, tween(BAR_FADE_MS))
		val state by model.state.collectAsState()
		val settings by settings.collectAsState()

		Box(modifier = Modifier.fillMaxSize().detailScrim { dim.value }) {
			val shownState = state
			val shownSettings = settings
			if (shownState != null && shownSettings != null) Details(shownState, shownSettings, headerFocus)
			TvHeaderBar(
				modifier = Modifier
					.align(Alignment.TopEnd)
					.drawFade { bar.value }
					.padding(top = 20.dp, end = with(LocalDensity.current) { 40.sp.toDp() })
					.onGloballyPositioned { anchors.barBottom.intValue = it.boundsInWindow().bottom.roundToInt() },
				focusRequester = headerFocus.activeButton,
				downFocus = rowsState.focusRequester,
				// Hidden while the rows have the focus: up leads to the buttons of the header first
				reachable = { !inRows && state != null },
			)
		}
	}

	@Composable
	private fun Details(state: DetailState, settings: Settings, headerFocus: ToolbarFocus) {
		val column by rowsModel.column.collectAsState()
		val settled by rowsModel.settled.collectAsState()
		val header = headerRow(state, settings)
		val showTechnical = settings.technical && state.item.type.hasTechnicalDetails
		val playback by model.playback.collectAsState()
		LaunchedEffect(showTechnical, settled, state.title.id, state.versions) {
			if (showTechnical && settled) model.loadPlayback()
		}
		val technical = remember(state.versions, state.title, showTechnical, playback) {
			if (showTechnical) DetailTechRow.of(context, state.title, state.versions, playback) else emptyList()
		}
		val tabs by tabs.collectAsState()
		val tabFocus = remember { FocusRequester() }
		val rows = remember(header, column, technical, settled, tabs) {
			// The technical details come last: they wait until no other row moves in above them
			listOf(header) + (tabs?.let { tabRows(it, column) } ?: column) + if (settled) technical else emptyList()
		}
		val keys = remember(header.buttons) { header.buttons.shown.anchorKeys { it.action } }
		val focus = rememberFocusAnchorHost(focusMemory.rows[DETAIL_HEADER], keys)

		Box(
			modifier = Modifier
				.fillMaxSize()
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
					rowGap = 12.dp,
					headerRow = true,
				) { row ->
					when (row) {
						is DetailHeaderRow -> DetailHeader(row, focus, anchors, headerActions, below = tabFocus.takeIf { tabs != null })
						is DetailTabsRow -> DetailTabStrip(row, tabFocus, tabActions)
						is DetailTechRow -> DetailTechCards(row, headerActions) { selector.onFocused(it, null) }
					}
				}
			}
		}

		LaunchedEffect(focusPlayback.intValue) {
			if (focusPlayback.intValue == 0) return@LaunchedEffect
			if (rowsState.focusedRow.intValue == 0) {
				focusMemory.rows[DETAIL_HEADER].anchor = null
				focus.restoreFocus(keys, force = true)
			}
			// Also when the rows keep the focus: on a later return it would be stale
			focusPlayback.intValue = 0
		}
		LaunchedEffect(offerResume.intValue) {
			if (offerResume.intValue == 0) return@LaunchedEffect
			val memory = focusMemory.rows[DETAIL_HEADER]
			val onPlay = focus.hasFocus && memory.anchor?.key == DetailAction.PLAY
			if (rowsState.focusedRow.intValue == 0 && (onPlay || !headerFocused)) {
				memory.anchor = null
				focus.restoreFocus(keys, force = true)
			}
			offerResume.intValue = 0
		}

		val scope = rememberCoroutineScope()
		Overlay(state, header) {
			overlay = null
			// Back from the menu's window the focus is where it was, or nowhere
			scope.launch { focus.restoreFocus(keys) }
		}
	}

	/** The tabs and the row of the open one, without its title: that is the tab. */
	private fun tabRows(tabs: DetailTabs, column: List<TvColumnRow>): List<TvColumnRow> {
		val open = column.firstOrNull { it.key == tabs.selected.key } as? ItemRow
		val strip = DetailTabsRow(tabs.shown(column.mapTo(HashSet()) { it.key }), tabs.selected.key, opened = open != null)
		return listOfNotNull(strip, open?.let { ItemRow(it.key, null, it.entries, it.queryType, it.backdropKey) })
	}

	@Composable
	private fun headerRow(state: DetailState, settings: Settings): DetailHeaderRow {
		val item = state.title
		val rights = remember(item.id, item.remoteTrailers, item.localTrailerCount, settings) {
			DetailRights(
				manageRecordings = Utils.canManageRecordings(userRepository.currentUser.value),
				trailer = TrailerUtils.hasPlayableTrailers(context, item),
				preroll = settings.preroll,
				players = settings.players,
				playsExternal = settings.playsExternal,
			)
		}
		val summary = remember(item.overview) { item.overview?.let(markdown::toAnnotatedString) ?: AnnotatedString("") }
		val logo = remember(item.id, item.imageTags, item.parentLogoImageTag) { imageHelper.getLogoImageUrl(item, LOGO_WIDTH) }
		val density = LocalDensity.current
		val hidden = settings.hideSpoilers && item.isSpoiler
		val poster = remember(item.id, item.imageTags, logo, density, hidden) { if (logo == null) poster(item, density, hidden) else null }
		return remember(state, rights, summary, logo, poster, settings, hidden) {
			val buttons = DetailActions.buttons(state, rights, LocalDateTime.now(), settings.buttons)
			DetailHeaderRow(state, buttons, summary, logo, poster, settings.showEnd, hidden)
		}
	}

	private fun poster(item: BaseItemDto, density: Density, hidden: Boolean): DetailPoster? {
		if (hidden) return item.spoilerFreeImage(wide = false)
			?.getUrl(api, maxHeight = with(density) { POSTER_HEIGHT.dp.roundToPx() })
			?.let { DetailPoster(it, POSTER_HEIGHT) }
		val height = when {
			imageHelper.getImageAspectRatio(item, false) > 1 -> POSTER_HEIGHT_WIDE
			item.type == BaseItemKind.PERSON || item.type == BaseItemKind.MUSIC_ARTIST -> POSTER_HEIGHT_PERSON
			else -> POSTER_HEIGHT
		}
		val pixels = with(density) { height.dp.roundToPx() }
		return imageHelper.getPrimaryImageUrl(item, false, null, pixels)?.let { DetailPoster(it, height) }
	}

	/** An episode with its series: its name alone says little. */
	private fun deletionName(item: BaseItemDto): String = when (item.type) {
		BaseItemKind.EPISODE -> listOfNotNull(item.seriesName, item.getDisplayName(context)).joinToString(" · ")
		else -> item.name.orEmpty()
	}

	@Suppress("CyclomaticComplexMethod")
	@Composable
	private fun Overlay(state: DetailState, header: DetailHeaderRow, onClose: () -> Unit) {
		when (val open = overlay) {
			null -> Unit
			DetailOverlay.Versions -> LibraryChoiceMenu(
				entries = state.versions.mapIndexed { index, source -> LibraryChoice(source.name.orEmpty(), index == state.version) },
				anchor = remember { anchors.of(DetailAction.VERSIONS) },
				onPick = model::chooseVersion,
				onClose = onClose,
			)

			DetailOverlay.More -> LibraryChoiceMenu(
				entries = header.buttons.menu.map { button ->
					LibraryChoice(button.player?.let { stringResource(button.text, it.name) } ?: stringResource(button.text), false)
				},
				anchor = remember { anchors.of(DetailAction.MORE) },
				onPick = { index ->
					header.buttons.menu.getOrNull(index)?.let { button -> button.player?.let(::playWith) ?: perform(button.action) }
				},
				// The entry may have opened the next one (versions, delete)
				onClose = { if (overlay == DetailOverlay.More) onClose() },
			)

			DetailOverlay.Tracks -> state.mediaSource?.let { source ->
				TrackMenu(state.item.id, source, tracks.current, remember { anchors.of(DetailAction.TRACKS) }, onChoose = tracks::choose, onClose = onClose)
			}

			DetailOverlay.Shuffle -> ShuffleMenu(
				anchor = remember { anchors.of(DetailAction.SHUFFLE) },
				onPick = { unwatched -> play(state.item, shuffle = true, unwatchedOnly = unwatched) },
				onClose = onClose,
			)

			DetailOverlay.Summary -> SummaryDialog(header.summary, onClose)
			is DetailOverlay.Delete -> ConfirmDialog(
				title = stringResource(R.string.item_delete_confirm_named, deletionName(open.item)),
				message = stringResource(R.string.item_delete_confirm_message),
				confirm = stringResource(R.string.lbl_yes),
				dismiss = stringResource(R.string.lbl_no),
				onConfirm = { model.delete(open.item) },
				onClose = onClose,
			)

			is DetailOverlay.CancelRecordings -> ConfirmDialog(
				title = stringResource(R.string.lbl_cancel_series),
				message = stringResource(R.string.msg_cancel_entire_series),
				confirm = stringResource(R.string.lbl_yes),
				dismiss = stringResource(R.string.lbl_no),
				onConfirm = { model.cancelSeriesRecording(open.timer) },
				onClose = onClose,
			)

			DetailOverlay.CancelSeries -> ConfirmDialog(
				title = stringResource(R.string.lbl_delete),
				message = stringResource(R.string.msg_cancel_entire_series),
				confirm = stringResource(R.string.lbl_cancel_series),
				dismiss = stringResource(R.string.lbl_no),
				onConfirm = model::cancelSeries,
				onClose = onClose,
			)

			is DetailOverlay.Options -> RecordingOptionsDialog(
				program = state.program ?: state.item,
				options = remember(open) { RecordingOptions.of(open.timer) },
				onSave = { model.saveSeriesTimer(it.applyTo(open.timer)) },
				onClose = onClose,
			)
		}
	}
}

/** Name of the rows of a details page among the view models: they start without a source. */
const val DETAIL_ROWS = "detailRows"

private val BaseItemKind.hasTechnicalDetails
	get() = this != BaseItemKind.PERSON && this != BaseItemKind.MUSIC_ARTIST && this != BaseItemKind.SERIES
