package org.jellyfin.androidtv.ui.tv.details

import android.content.ActivityNotFoundException
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.compose.content
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.ClockBehavior
import org.jellyfin.androidtv.ui.InteractionTrackerViewModel
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.composable.modifier.drawFade
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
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
import org.jellyfin.androidtv.ui.tv.rows.RowSelection
import org.jellyfin.androidtv.ui.tv.rows.ToolbarFocus
import org.jellyfin.androidtv.ui.tv.rows.TvColumnRow
import org.jellyfin.androidtv.ui.tv.rows.TvRows
import org.jellyfin.androidtv.ui.tv.rows.TvRowsFragment
import org.jellyfin.androidtv.ui.tv.rows.TvRowsState
import org.jellyfin.androidtv.util.ImageHelper
import org.jellyfin.androidtv.util.MarkdownRenderer
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.androidtv.util.Utils
import org.jellyfin.androidtv.util.apiclient.Response
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.isSpoiler
import org.jellyfin.androidtv.util.sdk.TrailerUtils
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.androidtv.util.spoilerFreeImage
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.core.parameter.parametersOf
import org.koin.core.qualifier.named
import timber.log.Timber
import java.time.LocalDateTime
import java.util.UUID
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
	data class Resume(val item: BaseItemDto) : DetailOverlay
	data object Summary : DetailOverlay
	data object Delete : DetailOverlay

	/** From the page of a broadcast. */
	data class CancelRecordings(val timer: String) : DetailOverlay

	/** From the page of the series recording. */
	data object CancelSeries : DetailOverlay
	data class Options(val timer: SeriesTimerInfoDto) : DetailOverlay
}

/** The page of a film, series, season, episode, person, artist, broadcast or series recording. */
@Suppress("TooManyFunctions")
class ItemDetailsFragment : TvRowsFragment() {
	private val api by inject<ApiClient>()
	private val navigationRepository by inject<NavigationRepository>()
	private val mediaManager by inject<MediaManager>()
	private val playbackHelper by inject<PlaybackHelper>()
	private val playbackLauncher by inject<PlaybackLauncher>()
	private val interactionTracker by inject<InteractionTrackerViewModel>()
	private val userRepository by inject<UserRepository>()
	private val imageHelper by inject<ImageHelper>()
	private val markdown by inject<MarkdownRenderer>()

	private val model: ItemDetailsViewModel by viewModel { parametersOf(readArguments()) }
	private val rowsModel: BrowseRowsViewModel by viewModel(named(DETAIL_ROWS))
	private val rowsState by lazy { TvRowsState(focusMemory.list, focusMemory.rows) }

	/** Everything the settings decide on this page, read again when they close. */
	private val settings = MutableStateFlow<Settings?>(null)
	private var overlay by mutableStateOf<DetailOverlay?>(null)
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
	)

	override val rows: List<TvColumnRow> get() = rowsModel.column.value
	override val selector get() = rowsModel.selector

	private fun readArguments(): DetailArguments {
		val arguments = requireArguments()
		return DetailArguments(
			itemId = Utils.uuidOrNull(arguments.getString(EXTRA_ITEM)),
			channelId = Utils.uuidOrNull(arguments.getString(EXTRA_CHANNEL)),
			program = arguments.getString(EXTRA_PROGRAM)?.let { Json.decodeFromString(BaseItemDto.serializer(), it) },
			seriesTimer = arguments.getString(EXTRA_SERIES_TIMER)?.let { Json.decodeFromString(SeriesTimerInfoDto.serializer(), it) },
		)
	}

	private fun readSettings(): Settings {
		val clock = userPreferences[UserPreferences.clockBehavior]
		return Settings(
			rows = DetailRowSettings(
				cast = userPreferences[UserPreferences.castEnabled],
				castSize = userPreferences[UserPreferences.castSize],
				chapters = userPreferences[UserPreferences.chaptersEnabled],
				layout = DetailLayout.rows(userPreferences),
			),
			technical = userPreferences[UserPreferences.techDetailsEnabled],
			showEnd = clock == ClockBehavior.ALWAYS || clock == ClockBehavior.IN_MENUS,
			preroll = (userPreferences[UserPreferences.resumeSubtractDuration].toIntOrNull() ?: 0).seconds,
			trailerPlayer = userPreferences[UserPreferences.trailerPlayer],
			hideSpoilers = userPreferences[UserPreferences.hideSpoilers],
			buttons = DetailLayout.buttons(userPreferences),
		)
	}

	override fun createCards(settings: CardSettings) =
		rowsModel.setFactory(CardBrowseRowFactory(requireContext(), api, settings))

	override fun onItemChanged(id: UUID) {
		model.onItemChanged(id)
		rowsModel.onItemChanged(id)
	}

	override fun onSettingsClosed() {
		settings.value = readSettings()
		// The backdrop has its switch there
		model.state.value?.let(::showBackdrop)
	}

	/** The backdrop belongs to the title, whatever has the focus. */
	override fun showBackdrop(selection: RowSelection) = Unit

	private fun showBackdrop(state: DetailState) = backgroundService.setBackground(state.title, sharp = true, vivid = true)

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		settings.value = readSettings()

		lifecycleScope.launch {
			combine(model.state.filterNotNull(), model.schedule, settings.filterNotNull()) { state, schedule, settings ->
				if (state.seriesTimer != null) schedule else DetailRows.of(state.title, settings.rows)
			}.distinctUntilChanged().collect { rowsModel.setRows(it) }
		}
		lifecycleScope.launch {
			repeatOnLifecycle(Lifecycle.State.RESUMED) {
				model.state.filterNotNull().distinctUntilChanged { old, new -> old.title.id == new.title.id }.collect(::showBackdrop)
			}
		}
		lifecycleScope.launch {
			repeatOnLifecycle(Lifecycle.State.STARTED) { model.events.collect(::onEvent) }
		}
	}

	override fun onResume() {
		super.onResume()
		model.onResumed()
		rowsModel.onResumed()
	}

	override fun onPause() {
		super.onPause()
		rowsModel.onPaused()
		model.onPaused()
	}

	private fun onEvent(event: DetailEvent) {
		when (event) {
			DetailEvent.Leave ->
				if (navigationRepository.canGoBack) navigationRepository.goBack()
				else navigationRepository.reset(Destinations.home)

			is DetailEvent.OpenTrackList -> navigationRepository.navigate(Destinations.itemList(event.id), true)
			is DetailEvent.Message ->
				Toast.makeText(requireContext(), getString(event.text, event.argument), Toast.LENGTH_LONG).show()

			DetailEvent.FocusPlayback -> focusPlayback.intValue++
			DetailEvent.OfferResume -> offerResume.intValue++
			is DetailEvent.Play -> playbackLauncher.launch(requireContext(), event.items, 0)
			is DetailEvent.Resume -> resume(event.item)
			DetailEvent.ReloadRows -> rowsModel.reloadOutdated()
		}
	}

	private fun resume(item: BaseItemDto) {
		val isNextEpisode = item.id != model.state.value?.item?.id
		val started = (item.userData?.playbackPositionTicks ?: 0) > 0
		// The page says where the title itself goes on; of the next episode only its menu can
		if (isNextEpisode && started) overlay = DetailOverlay.Resume(item)
		else play(item, if (started) resumePosition(item, preroll) else Duration.ZERO)
	}

	private val preroll get() = settings.value?.preroll ?: Duration.ZERO

	private fun play(item: BaseItemDto, position: Duration = Duration.ZERO, shuffle: Boolean = false) {
		val context = requireContext()
		val intros = position == Duration.ZERO && item.type == BaseItemKind.MOVIE
		playbackHelper.getItemsToPlay(context, item, intros, shuffle, onItems { items ->
			interactionTracker.notifyStartSession(item, items)
			playbackLauncher.launch(context, items, position.inWholeMilliseconds.toInt(), false, 0, shuffle)
		})
	}

	@Suppress("DEPRECATION")
	private fun onItems(block: (List<BaseItemDto>) -> Unit) = object : Response<List<BaseItemDto>>(lifecycle) {
		override fun onResponse(response: List<BaseItemDto>) {
			if (isActive && response.isNotEmpty()) block(response)
		}
	}

	private fun addToQueue(item: BaseItemDto) {
		if (item.type == BaseItemKind.AUDIO) mediaManager.queueAudioItem(item)
		else playbackHelper.getItemsToPlay(requireContext(), item, false, false, onItems(mediaManager::addToAudioQueue))
	}

	private fun playTrailers(item: BaseItemDto) {
		if ((item.localTrailerCount ?: 0) > 0) {
			model.playLocalTrailers()
			return
		}
		try {
			TrailerUtils.getExternalTrailerIntent(requireContext(), item)?.let(::startActivity)
		} catch (error: ActivityNotFoundException) {
			Timber.w(error, "Unable to open external trailer")
			Toast.makeText(requireContext(), R.string.no_player_message, Toast.LENGTH_LONG).show()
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

	@Suppress("CyclomaticComplexMethod")
	private fun perform(action: DetailAction) {
		val state = model.state.value ?: return
		val item = state.item
		when (action) {
			DetailAction.RESUME -> model.resume()
			DetailAction.PLAY -> play(item)
			DetailAction.SHUFFLE -> play(item, shuffle = true)
			DetailAction.QUEUE -> addToQueue(item)
			DetailAction.INSTANT_MIX -> playbackHelper.playInstantMix(requireContext(), item)
			DetailAction.VERSIONS -> overlay = DetailOverlay.Versions
			DetailAction.TRAILER -> playTrailers(item)
			DetailAction.RECORD -> model.toggleRecording()
			DetailAction.RECORD_SERIES ->
				state.program?.seriesTimerId.let { if (it == null) model.recordSeries() else overlay = DetailOverlay.CancelRecordings(it) }

			DetailAction.SERIES_SETTINGS -> lifecycleScope.launch {
				model.seriesTimer()?.let { overlay = DetailOverlay.Options(it) }
			}

			DetailAction.WATCHED -> model.togglePlayed()
			DetailAction.FAVORITE -> model.toggleFavorite()
			DetailAction.PREVIOUS_EPISODE -> state.previous?.let { navigationRepository.navigate(Destinations.itemDetails(it)) }
			DetailAction.GO_TO_SERIES -> item.seriesId?.let { navigationRepository.navigate(Destinations.itemDetails(it)) }
			DetailAction.OPEN_ARTIST -> item.albumArtists?.firstOrNull()?.let { navigationRepository.navigate(Destinations.itemDetails(it.id)) }
			DetailAction.DELETE -> overlay = DetailOverlay.Delete
			DetailAction.CANCEL_SERIES -> overlay = DetailOverlay.CancelSeries
			DetailAction.MORE -> overlay = DetailOverlay.More
		}
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
		JellyfinTheme { Details() }
	}

	@Composable
	private fun Details() {
		val headerFocus = remember { ToolbarFocus() }
		val inRows by remember { derivedStateOf { rowsState.focusedRow.intValue > 0 } }
		val dim = animateFloatAsState(if (inRows) 1f else 0f, tween(DIM_MS))
		val bar = animateFloatAsState(if (inRows) 0f else 1f, tween(BAR_FADE_MS))
		val state by model.state.collectAsState()
		val settings by settings.collectAsState()

		Box(modifier = Modifier.fillMaxSize().detailScrim { dim.value }) {
			val shownState = state
			val shownSettings = settings
			if (shownState != null && shownSettings != null) Page(shownState, shownSettings, headerFocus)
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
	private fun Page(state: DetailState, settings: Settings, headerFocus: ToolbarFocus) {
		val column by rowsModel.column.collectAsState()
		val settled by rowsModel.settled.collectAsState()
		val header = headerRow(state, settings)
		val showTechnical = settings.technical && state.item.type.hasTechnicalDetails
		val playback by model.playback.collectAsState()
		LaunchedEffect(showTechnical, settled, state.title.id, state.versions) {
			if (showTechnical && settled) model.loadPlayback()
		}
		val technical = remember(state.versions, state.title, showTechnical, playback) {
			if (showTechnical) DetailTechRow.of(requireContext(), state.title, state.versions, playback) else emptyList()
		}
		val rows = remember(header, column, technical, settled) {
			// The technical details come last: they wait until no other row moves in above them
			listOf(header) + column + if (settled) technical else emptyList()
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
						is DetailHeaderRow -> DetailHeader(row, focus, anchors, headerActions)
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

	@Composable
	private fun headerRow(state: DetailState, settings: Settings): DetailHeaderRow {
		val item = state.title
		val rights = remember(item.id, item.remoteTrailers, item.localTrailerCount, settings) {
			DetailRights(
				manageRecordings = Utils.canManageRecordings(userRepository.currentUser.value),
				trailer = TrailerUtils.hasPlayableTrailers(requireContext(), item),
				preroll = settings.preroll,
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
				entries = header.buttons.menu.map { LibraryChoice(stringResource(it.text), false) },
				anchor = remember { anchors.of(DetailAction.MORE) },
				onPick = { index -> header.buttons.menu.getOrNull(index)?.let { perform(it.action) } },
				// The entry may have opened the next one (versions, delete)
				onClose = { if (overlay == DetailOverlay.More) onClose() },
			)

			is DetailOverlay.Resume -> {
				val position = resumePosition(open.item, preroll)
				LibraryChoiceMenu(
					entries = listOf(
						LibraryChoice(stringResource(R.string.lbl_resume_from, TimeUtils.formatMillis(position.inWholeMilliseconds)), false),
						LibraryChoice(stringResource(R.string.lbl_from_beginning), false),
					),
					anchor = remember { anchors.of(DetailAction.RESUME) },
					onPick = { index -> play(open.item, if (index == 0) position else Duration.ZERO) },
					onClose = onClose,
				)
			}

			DetailOverlay.Summary -> SummaryDialog(header.summary, onClose)
			DetailOverlay.Delete -> ConfirmDialog(
				title = stringResource(R.string.item_delete_confirm_title),
				message = stringResource(R.string.item_delete_confirm_message),
				confirm = stringResource(R.string.lbl_yes),
				dismiss = stringResource(R.string.lbl_no),
				onConfirm = model::delete,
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

	companion object {
		const val EXTRA_ITEM = "ItemId"
		const val EXTRA_CHANNEL = "ChannelId"
		const val EXTRA_PROGRAM = "ProgramInfo"
		const val EXTRA_SERIES_TIMER = "SeriesTimer"
	}
}

/** Name of the rows of a details page among the view models: they start without a source. */
const val DETAIL_ROWS = "detailRows"

private val BaseItemKind.hasTechnicalDetails
	get() = this != BaseItemKind.PERSON && this != BaseItemKind.MUSIC_ARTIST && this != BaseItemKind.SERIES
