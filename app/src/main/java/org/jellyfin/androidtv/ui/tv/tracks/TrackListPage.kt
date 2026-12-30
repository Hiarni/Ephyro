package org.jellyfin.androidtv.ui.tv.tracks

import android.view.KeyEvent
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.onKeyEvent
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.CustomMessage
import org.jellyfin.androidtv.data.repository.CustomMessageRepository
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.ui.composable.modifier.drawFade
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncher
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction
import org.jellyfin.androidtv.ui.itemhandling.LaunchContext
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.page.Page
import org.jellyfin.androidtv.ui.navigation.page.PageHost
import org.jellyfin.androidtv.ui.playback.AudioEventListener
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.playback.PlaybackLauncher
import org.jellyfin.androidtv.ui.playback.PlaybackState
import org.jellyfin.androidtv.ui.tv.details.DETAIL_HEADER
import org.jellyfin.androidtv.ui.tv.details.DetailAction
import org.jellyfin.androidtv.ui.tv.details.DetailAnchors
import org.jellyfin.androidtv.ui.tv.details.DetailButtons
import org.jellyfin.androidtv.ui.tv.details.DetailHeaderActions
import org.jellyfin.androidtv.ui.tv.details.DetailHeaderRow
import org.jellyfin.androidtv.ui.tv.details.DetailPoster
import org.jellyfin.androidtv.ui.tv.details.DetailState
import org.jellyfin.androidtv.ui.tv.details.DetailTitleText
import org.jellyfin.androidtv.ui.tv.details.SummaryDialog
import org.jellyfin.androidtv.ui.tv.focus.FocusAnchor
import org.jellyfin.androidtv.ui.tv.focus.TvFocusViewModel
import org.jellyfin.androidtv.ui.tv.focus.anchorKeys
import org.jellyfin.androidtv.ui.tv.focus.rememberFocusAnchorHost
import org.jellyfin.androidtv.ui.tv.header.TvHeaderBar
import org.jellyfin.androidtv.ui.tv.menu.TvItemMenus
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import org.jellyfin.androidtv.ui.tv.rows.ToolbarFocus
import org.jellyfin.androidtv.util.ImageHelper
import org.jellyfin.androidtv.util.KeyProcessor
import org.jellyfin.androidtv.util.MarkdownRenderer
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.newMessages
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.core.component.inject
import org.koin.core.parameter.parametersOf
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.itemhandling.loadWhileStarted
import org.jellyfin.androidtv.ui.tv.details.ShuffleMenu
import org.jellyfin.androidtv.ui.tv.details.resumePosition

private const val BAR_FADE_MS = 200
private const val POSTER_HEIGHT = 200
private const val MILLIS = 1_000L

/** Most lists are there sooner. */
private const val LOADING_DELAY_MS = 400L

/** The page of an album or a playlist, or the favorite songs of a music library. */
@Suppress("TooManyFunctions")
class TrackListPage(host: PageHost, private val arguments: TrackListArguments) : Page(host) {
	private val backgroundService by inject<BackgroundService>()
	private val navigationRepository by inject<NavigationRepository>()
	private val customMessageRepository by inject<CustomMessageRepository>()
	private val mediaManager by inject<MediaManager>()
	private val itemLauncher by inject<ItemLauncher>()
	private val playbackHelper by inject<PlaybackHelper>()
	private val playbackLauncher by inject<PlaybackLauncher>()
	private val keyProcessor by inject<KeyProcessor>()
	private val imageHelper by inject<ImageHelper>()
	private val markdown by inject<MarkdownRenderer>()
	private val userPreferences by inject<UserPreferences>()
	private var starting: Job? = null

	/** Whether a button of the header, or the summary, ever had the focus. */
	private var headerFocused = false

	private val model: TrackListViewModel by viewModel { parametersOf(arguments) }
	private val focusMemory by memory<TvFocusViewModel>()
	private val menus by lazy { TvItemMenus(keyProcessor, activity) }
	private val focus = TrackListFocus()
	private val anchors = DetailAnchors()
	private val playing = PlayingTrack()
	private var hasQueue by mutableStateOf(false)
	private var showSummary by mutableStateOf(false)
	private var showShuffle by mutableStateOf(false)

	private val audioListener = object : AudioEventListener {
		override fun onPlaybackStateChange(newState: PlaybackState, currentItem: BaseItemDto?) = updatePlaying()
		override fun onProgress(pos: Long, duration: Long) {
			playing.seconds = pos / MILLIS
		}

		override fun onQueueStatusChanged(hasQueue: Boolean) = updatePlaying()
	}

	private fun updatePlaying() {
		playing.id = if (mediaManager.isPlayingAudio) mediaManager.currentAudioItem?.id else null
		playing.index = mediaManager.currentAudioIndex + model.linesBeforeQueue
		playing.seconds = mediaManager.currentAudioPosition / MILLIS
		hasQueue = mediaManager.hasAudioQueueItems()
	}

	override fun onCreate() {
		lifecycleScope.launch {
			repeatOnLifecycle(Lifecycle.State.RESUMED) {
				model.state.map { it?.backdrop }.distinctUntilChanged { old, new -> old?.id == new?.id }.collect {
					if (it != null) backgroundService.setBackground(it) else backgroundService.clearBackgrounds()
				}
			}
		}
		lifecycleScope.launch {
			repeatOnLifecycle(Lifecycle.State.STARTED) { model.events.collect(::onEvent) }
		}
		customMessageRepository.newMessages(lifecycle)
			.onEach { message -> if (message is CustomMessage.RefreshCurrentItem) model.onItemChanged(message.itemId) }
			.launchIn(lifecycleScope)
	}

	override fun onResume() {
		mediaManager.addAudioEventListener(audioListener)
		updatePlaying()
		model.onResumed()
	}

	override fun onPause() {
		mediaManager.removeAudioEventListener(audioListener)
		model.onPaused()
	}

	private fun onEvent(event: TrackListEvent) {
		when (event) {
			TrackListEvent.Leave -> navigationRepository.leave()

			is TrackListEvent.Message -> Toast.makeText(context, event.text, Toast.LENGTH_LONG).show()
			is TrackListEvent.Play -> play(event.items, event.index, event.shuffle)
			is TrackListEvent.Queue -> mediaManager.addToAudioQueue(event.items)
		}
	}

	private fun play(items: List<BaseItemDto>, index: Int = 0, shuffle: Boolean = false) {
		val item = items[index]
		val preroll = (userPreferences[UserPreferences.resumeSubtractDuration].toIntOrNull() ?: 0).seconds
		starting?.cancel()
		starting = lifecycleScope.launch {
			// The further files of a title push the ones after it back. The same title may be in a playlist twice
			val queue = loadWhileStarted(lifecycle) { playbackHelper.withParts(items) } ?: return@launch
			val start = queue.indexOfFirst { it === item }
			playbackLauncher.launch(context, queue, resumePosition(item, preroll).inWholeMilliseconds.toInt(), false, start, shuffle)
		}
	}

	private val headerActions = object : DetailHeaderActions {
		// With a queue, also a paused one, PLAY goes on with the music
		override val takesPlay get() = !mediaManager.hasAudioQueueItems() && model.state.value != null

		override fun onPlay() = model.resume()
		override fun onSummary() {
			showSummary = true
		}

		override fun onFocused(action: DetailAction?, index: Int) {
			if (action != null) focusMemory.rows[DETAIL_HEADER].anchor = FocusAnchor(action, index)
			headerFocused = true
			focusMemory.list.anchor = FocusAnchor(DETAIL_HEADER, 0)
			focus.index.intValue = 0
		}

		override fun onButton(action: DetailAction) {
			val state = model.state.value ?: return
			when (action) {
				DetailAction.RESUME -> model.resume()
				DetailAction.PLAY -> model.play()
				DetailAction.QUEUE -> model.queue()
				// The server also has the titles beyond the end of a very long list
				DetailAction.SHUFFLE ->
					if (TrackListActions.canShuffleUnwatched(state)) showShuffle = true
					else if (state.isFavorites || (state.loaded && state.tracks.isEmpty())) model.play(shuffle = true)
					else playbackHelper.retrieveAndPlay(state.item.id, true, context)

				DetailAction.INSTANT_MIX -> playbackHelper.playInstantMix(context, state.item)
				DetailAction.FAVORITE -> model.toggleFavorite()
				DetailAction.OPEN_ARTIST ->
					state.item.albumArtists?.firstOrNull()?.let { navigationRepository.navigate(Destinations.itemDetails(it.id)) }

				else -> Unit
			}
		}
	}

	private val trackActions = object : TrackActions {
		override val takesPlay get() = !mediaManager.isPlayingAudio && !mediaManager.hasAudioQueueItems()

		override fun onMenu(track: Track, anchor: TvMenuAnchorSource) {
			val rowItem = BaseItemDtoBaseRowItem(track.item)
			val state = model.state.value ?: return
			menus.show(rowItem, TrackListActions.menu(state, track), anchor) { action ->
				when (action) {
					ItemMenuAction.Open -> itemLauncher.launch(rowItem, LaunchContext(listOf(rowItem), 0), context, shown)
					ItemMenuAction.PlayFromHere -> model.play(model.state.value?.tracks.orEmpty().indexOfFirst { it.key == track.key })
					ItemMenuAction.Play -> play(listOf(track.item))
					ItemMenuAction.AddToQueue -> mediaManager.queueAudioItem(track.item)
					ItemMenuAction.MoveInPlaylist -> model.startMove(track)
					ItemMenuAction.RemoveFromPlaylist -> model.remove(track)
					else -> return@show false
				}
				true
			}
		}

		override fun onMove(lines: Int) = model.moveBy(lines)
		override fun onDrop() = model.dropMoved()
		override fun onCancelMove() = model.cancelMove()
	}

	/** While music plays, the keys of the player work on the whole page; paused music goes on with PLAY. */
	private fun onMediaKey(event: KeyEvent): Boolean {
		val isPlay = event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY || event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
		if (!mediaManager.isPlayingAudio) {
			if (!isPlay || !mediaManager.hasAudioQueueItems()) return false
			if (event.action == KeyEvent.ACTION_UP) mediaManager.togglePlayPause()
			return true
		}
		val run: () -> Unit = when (event.keyCode) {
			KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> mediaManager::togglePlayPause
			KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { { mediaManager.nextAudioItem() } }
			KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND -> { { mediaManager.prevAudioItem() } }
			else -> return false
		}
		if (event.action == KeyEvent.ACTION_UP) run()
		return true
	}

	@Composable
	override fun Content() {
		val toolbar = remember { ToolbarFocus() }
		val inTracks by remember { derivedStateOf { focus.index.intValue > 0 } }
		val bar = animateFloatAsState(if (inTracks) 0f else 1f, tween(BAR_FADE_MS))
		val state by model.state.collectAsState()

		Box(modifier = Modifier.fillMaxSize().onKeyEvent { onMediaKey(it.nativeKeyEvent) }) {
			val loaded = state
			if (loaded != null) Tracks(loaded, toolbar) else Loading()
			TvHeaderBar(
				modifier = Modifier
					.align(Alignment.TopEnd)
					.drawFade { bar.value }
					.padding(top = 20.dp, end = with(LocalDensity.current) { 40.sp.toDp() })
					.onGloballyPositioned { anchors.barBottom.intValue = it.boundsInWindow().bottom.roundToInt() },
				focusRequester = toolbar.activeButton,
				downFocus = focus.requester,
				// Hidden while a line has the focus: up leads to the buttons of the header first
				reachable = { !inTracks && state != null },
			)
		}
	}

	@Composable
	private fun Loading() {
		var late by remember { mutableStateOf(false) }
		LaunchedEffect(Unit) {
			delay(LOADING_DELAY_MS)
			late = true
		}
		if (late) DetailTitleText(stringResource(R.string.loading), Modifier.padding(start = 56.dp, top = 70.dp))
	}

	@Composable
	private fun Tracks(state: TrackListState, toolbar: ToolbarFocus) {
		val header = headerRow(state)
		val keys = remember(header.buttons) { header.buttons.shown.anchorKeys { it.action } }
		val headerFocus = rememberFocusAnchorHost(focusMemory.rows[DETAIL_HEADER], keys)
		TrackListScreen(
			header = header,
			headerFocus = headerFocus,
			headerActions = headerActions,
			anchors = anchors,
			tracks = state.tracks,
			moving = state.moving,
			playing = playing,
			memory = focusMemory.list,
			focus = focus,
			menus = menus,
			actions = trackActions,
			modifier = Modifier
				.fillMaxSize()
				.focusProperties { onExit = { if (requestedFocusDirection == FocusDirection.Up) toolbar.request() } }
				.focusGroup(),
		)

		// The titles come after the buttons: what goes on with the list takes the focus from "play", unless the user moved
		val offersResume = header.buttons.shown.any { it.action == DetailAction.RESUME }
		var offeredResume by remember { mutableStateOf(offersResume) }
		LaunchedEffect(offersResume) {
			val headerMemory = focusMemory.rows[DETAIL_HEADER]
			// It may also have gone up to the bar, or to the summary
			val onPlay = headerFocus.hasFocus && headerMemory.anchor?.key == DetailAction.PLAY
			if (offersResume && !offeredResume && focus.index.intValue == 0 && (onPlay || !headerFocused)) {
				headerMemory.anchor = null
				headerFocus.restoreFocus(keys, force = true)
			}
			offeredResume = offersResume
		}

		val scope = rememberCoroutineScope()
		if (showSummary) SummaryDialog(header.summary) {
			showSummary = false
			scope.launch { headerFocus.restoreFocus(keys) }
		}
		if (showShuffle) ShuffleMenu(
			anchor = remember { anchors.of(DetailAction.SHUFFLE) },
			onPick = { unwatched -> playbackHelper.retrieveAndPlay(state.item.id, true, context, unwatchedOnly = unwatched) },
			onClose = {
				showShuffle = false
				scope.launch { headerFocus.restoreFocus(keys) }
			},
		)
	}

	@Composable
	private fun headerRow(state: TrackListState): DetailHeaderRow {
		val item = state.item
		val summary = remember(item.overview) { item.overview?.let(markdown::toAnnotatedString) ?: AnnotatedString("") }
		val density = LocalDensity.current
		val poster = remember(item.id, item.imageTags, density) { poster(state, density) }
		return remember(state.item, state.isFavorites, state.tracks, hasQueue, summary, poster) {
			DetailHeaderRow(
				state = DetailState(item),
				buttons = DetailButtons(TrackListActions.buttons(state, hasQueue), emptyList()),
				summary = summary,
				logo = null,
				poster = poster,
				showEnd = false,
				watched = TrackListActions.watchedCount(state),
			)
		}
	}

	private fun poster(state: TrackListState, density: Density): DetailPoster {
		val url = if (state.isFavorites) "android.resource://${context.packageName}/${R.drawable.favorites}"
		else imageHelper.getPrimaryImageUrl(state.item, false, null, with(density) { POSTER_HEIGHT.dp.roundToPx() })
		return DetailPoster(url, POSTER_HEIGHT, placeholder = R.drawable.ic_album)
	}
}
