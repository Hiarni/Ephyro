package org.jellyfin.androidtv.ui.player.video

import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.model.ChapterItemInfo
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.PlayerChapterMarks
import org.jellyfin.androidtv.preference.constant.PlayerControlsStyle
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.clock.HeaderClock
import org.jellyfin.androidtv.ui.base.motion.MotionSettings
import org.jellyfin.androidtv.ui.composable.rememberQueueEntry
import org.jellyfin.androidtv.ui.livetv.LiveTvRepository
import org.jellyfin.androidtv.ui.player.base.PlayerZoomState
import org.jellyfin.androidtv.ui.tv.details.DetailServer
import org.jellyfin.androidtv.ui.tv.guide.ProgramAction
import org.jellyfin.androidtv.util.ImageHelper
import org.jellyfin.androidtv.util.MarkdownRenderer
import org.jellyfin.androidtv.util.Utils
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.androidtv.util.getTimeFormatter
import org.jellyfin.androidtv.util.hidesSpoilersOf
import org.jellyfin.androidtv.util.sdk.buildChapterItems
import org.jellyfin.androidtv.util.sdk.getSeasonEpisodeName
import org.jellyfin.androidtv.util.spoilerFreeImage
import org.jellyfin.playback.core.mediastream.isLiveChannel
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.baseItemFlow
import org.jellyfin.playback.jellyfin.queue.mediaSourceId
import org.jellyfin.playback.jellyfin.track.PlaybackTracks
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.extensions.ticks
import org.koin.compose.koinInject
import java.time.LocalDateTime

private val EdgeX = 48.dp
private val EdgeY = 28.dp
private const val FADE_MS = 160
private const val ENDS_UPDATE_MS = 5_000L
private const val BUFFERING_DELAY_MS = 600L
private const val LOGO_WIDTH = 600
private const val CARD_IMAGE_WIDTH = 320
private const val DRAWER_WIDTH = 0.34f
private const val DRAWER_BAR_WIDTH = 0.62f
private const val TOP_SHADE = 0.34f
private const val FOCUS_FRAMES = 2
private const val BOTTOM_SHADE = 0.52f

/** Everything that lies over the picture of the video player, and the keys of the remote. */
@Composable
@Suppress("LongMethod", "CyclomaticComplexMethod")
fun VideoPlayerControls(session: PlayerSession, state: PlayerControlState, zoom: PlayerZoomState, cover: PictureCover) {
	val context = LocalContext.current
	val api = koinInject<ApiClient>()
	val imageHelper = koinInject<ImageHelper>()
	val imageLoader = koinInject<ImageLoader>()
	val userPreferences = koinInject<UserPreferences>()
	val motion by koinInject<MotionSettings>().motion
	val options = state.options

	val entry by rememberQueueEntry(session.playbackManager)
	val item = entry?.run { baseItemFlow.collectAsState(baseItem) }?.value
	val live = entry?.isLiveChannel == true
	val source = remember(item, entry) { item?.mediaSources?.let { all -> all.firstOrNull { it.id == entry?.mediaSourceId } ?: all.firstOrNull() } }
	val hidden = remember(item) { userPreferences.hidesSpoilersOf(item) }
	val markdown = koinInject<MarkdownRenderer>()
	val liveProgram by remember(session) { session.liveTv?.program ?: MutableStateFlow(null) }.collectAsState()
	val texts = remember(item, source, liveProgram) {
		if (live) item?.let { liveTexts(context, it, liveProgram) }
		else item?.let { playerTexts(context, it, source, it.overview?.takeIf { !hidden }?.let(markdown::toAnnotatedString)) }
	}
	val logo = remember(item) { item?.takeIf { !live }?.let { imageHelper.getLogoImageUrl(it, LOGO_WIDTH) } }
	val chapters = remember(item) { item?.takeIf { !live }?.buildChapterItems().orEmpty().takeIf { it.size > 1 }.orEmpty() }
	val tracks by remember(session) { session.tracks?.tracks ?: MutableStateFlow(PlaybackTracks()) }.collectAsState()
	val paused by session.pausedChanges.collectAsState(false)
	val buffering by session.playbackManager.state.buffering.collectAsState()
	val trickplay = remember { TrickplayPictures(api, imageLoader, context) }
	val hasPictures = options.seekPreview && trickplay.has(item, source?.id)

	val scope = rememberCoroutineScope()
	val server = koinInject<DetailServer>()
	val refresh = koinInject<DataRefreshService>()
	val liveTvRepository = koinInject<LiveTvRepository>()
	val user by koinInject<UserRepository>().currentUser.collectAsState()
	val recording = remember(session) { LiveRecording(server, refresh, session.liveTv, scope, context) }
	LaunchedEffect(liveProgram?.program?.id) { recording.follow(liveProgram?.program) }
	val recordActions = if (live) recording.actions(Utils.canManageRecordings(user)) else emptyList()

	val subtitleServer = koinInject<SubtitleServer>()
	val search = remember(session) {
		SubtitleSearch(subtitleServer, session.tracks, scope) { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
			.apply { language = preferredSubtitleLanguage(user) }
	}
	LaunchedEffect(search, user?.id) { search.checkAvailable(user.maySearchSubtitles()) }

	// Loaded after the start of the first channel
	val channels by liveTvRepository.channels.collectAsState()
	val focus = remember { PlayerFocus() }
	val root = remember { FocusRequester() }
	val abilities = PlayerAbilities(
		live = live,
		hasNext = !live && remember(entry) { session.hasNext },
		hasPrevious = !live && remember(entry) { session.hasPrevious },
		subtitles = tracks.subtitles.isNotEmpty() || (search.available && !live),
		audio = tracks.audio.size > 1 || (tracks.audio.isNotEmpty() && session.canShiftAudio),
		chapters = chapters.isNotEmpty(),
		previousChannel = live && remember(entry, channels) { liveTvRepository.indexOf(liveTvRepository.previousChannel) != -1 },
		record = recordActions.isNotEmpty(),
	)
	val barItems = playerBarItems(options, abilities)
	val menuItems = playerMenuItems(options, abilities)
	val page = state.showsPage(paused)

	LaunchedEffect(entry) {
		trickplay.clear()
		state.onItemChanged()
	}
	LaunchedEffect(session) { session.streamChanges.collect { session.readSubtitleDelay() } }
	FollowSkipOffers(session, state)
	MatchFrameRate(source.takeIf { !live }, live, userPreferences[UserPreferences.refreshRateSwitchingBehavior])
	LaunchedEffect(session) { session.pausedChanges.collect(state::onPausedChanged) }

	// One place decides who has the focus. An open menu and the rows take it themselves
	val menuOpen = state.menu != null
	LaunchedEffect(state.layer, menuOpen, page) {
		if (menuOpen) return@LaunchedEffect
		when (state.layer) {
			PlayerLayer.NONE, PlayerLayer.SEEK, PlayerLayer.SUBTITLE_SHIFT, PlayerLayer.AUDIO_SHIFT -> {
				focus.last = PlayerTransport.PLAY
				runCatching { root.requestFocus() }
			}
			PlayerLayer.BAR -> {
				withFrameNanos { }
				focus.restore()
			}
			else -> Unit
		}
	}

	// What had it can go away: a button the next video does not have, a card, a row that found nothing. Without a focus no key arrives
	var hasFocus by remember { mutableStateOf(false) }
	LaunchedEffect(hasFocus) {
		if (hasFocus) return@LaunchedEffect
		repeat(FOCUS_FRAMES) { withFrameNanos { } }
		if (state.layer == PlayerLayer.BAR && state.menu == null) focus.restore()
		withFrameNanos { }
		runCatching { root.requestFocus() }
	}

	// Newer ones say it here
	BackHandler(onBack = state::back)
	val backPressed = remember { mutableStateOf(false) }

	fun onButton(button: PlayerBarItem) {
		when (button) {
			PlayerTransport.PREVIOUS -> session.previous()
			PlayerTransport.REWIND -> state.jump(forward = false)
			PlayerTransport.PLAY -> if (paused) state.play() else state.pause()
			PlayerTransport.FORWARD -> state.jump(forward = true)
			PlayerTransport.NEXT -> session.next()
			PlayerTransport.PREVIOUS_CHANNEL -> session.previousChannel(liveTvRepository.previousChannel)
			PlayerTransport.CHANNELS -> state.open(PlayerLayer.CHANNELS)
			PlayerTransport.GUIDE -> state.open(PlayerLayer.GUIDE)
			// Only a question when there is a choice, or something to lose
			PlayerTransport.RECORD ->
				if (recordActions == listOf(ProgramAction.RECORD)) recording.run(ProgramAction.RECORD) else state.openMenu(PlayerMenu.RECORD)
			PlayerTransport.MORE, PlayerTransport.SETTINGS -> state.openMenu(PlayerMenu.MORE)
			PlayerButton.SUBTITLES -> state.openMenu(PlayerMenu.SUBTITLES)
			PlayerButton.AUDIO -> state.openMenu(PlayerMenu.AUDIO)
			PlayerButton.SLEEP_TIMER -> state.openMenu(PlayerMenu.SLEEP_TIMER)
			PlayerButton.SPEED -> state.openMenu(PlayerMenu.SPEED)
			PlayerButton.QUALITY -> state.openMenu(PlayerMenu.QUALITY)
			PlayerButton.ZOOM -> state.openMenu(PlayerMenu.ZOOM)
			PlayerButton.CHAPTERS -> state.open(PlayerLayer.CHAPTERS)
			PlayerButton.NIGHT_MODE -> session.toggleNightMode()
			PlayerButton.INFO -> {
				state.closeMenus()
				state.toggleInfo()
			}
		}
	}

	Box(
		modifier = Modifier
			.fillMaxSize()
			.onPreviewKeyEvent { event ->
				val native = event.nativeKeyEvent
				if (native.keyCode != KeyEvent.KEYCODE_BACK) return@onPreviewKeyEvent state.onKey(native.keyCode, native.action, native.repeatCount)
				// Only older versions of Android send back as a key. It counts when it is let go: what has the focus may be gone after
				// that, and the rest of the press would reach the activity, which closes the player
				when {
					native.action == KeyEvent.ACTION_DOWN -> backPressed.value = true
					backPressed.value -> {
						backPressed.value = false
						if (!native.isCanceled) state.back()
					}
				}
				true
			}
			.onFocusChanged { hasFocus = it.hasFocus }
			.focusRequester(root)
			.focusable(),
	) {
		val drawer = options.style == PlayerControlsStyle.DRAWER
		val barVisible = state.layer == PlayerLayer.BAR || state.layer == PlayerLayer.SEEK
		// While the bar fades it stays what it was: the video plays again by then, and the layer is another one
		val look = remember { BarLook() }
		if (barVisible) {
			look.seekOnly = state.layer == PlayerLayer.SEEK
			look.page = page
		}
		val seekOnly = look.seekOnly
		val showPage = look.page
		val endsAt by rememberEndText(session, paused, barVisible)
		val sleep = if (barVisible) sleepTimerText(session.item?.id) else null
		val strength = options.dim.alpha

		Fading(visible = barVisible, transitions = motion.transitions) {
			Shade(strength, whole = showPage && !seekOnly, top = !seekOnly)
			if (!seekOnly && texts != null) {
				val facts = listOfNotNull((if (showPage) texts.pageFacts else texts.facts).takeIf { it.isNotEmpty() }, endsAt.takeIf { !live && it.isNotEmpty() }, sleep)
				Column(
					verticalArrangement = Arrangement.spacedBy(10.dp),
					modifier = Modifier
						.align(if (drawer && !showPage) Alignment.BottomStart else Alignment.TopStart)
						.padding(start = EdgeX, top = EdgeY, bottom = if (drawer && !showPage) 142.dp else 0.dp)
						.fillMaxWidth(if (showPage) 0.62f else 0.7f),
				) {
					PlayerTitle(texts, logo, facts.joinToString(" · "), large = showPage)
					if (showPage) {
						texts.overview?.let { PlayerText(it, 15, color = EphyroColors.Text.copy(alpha = 0.88f), maxLines = 3) }
						if (texts.formats.isNotEmpty()) FormatMarks(texts.formats)
					}
				}
				if (options.clock) HeaderClock(modifier = Modifier.align(Alignment.TopEnd).padding(top = 20.dp, end = EdgeX), shadow = true)
			}

			// Whatever part the video is in, also long after the offer went away
			val skippable = rememberSkippable(session, barVisible && !seekOnly)
			var barHeight by remember { mutableIntStateOf(0) }
			if (skippable != null && !seekOnly) SkipButton(
				type = skippable,
				onClick = state::skip,
				modifier = Modifier
					.align(if (drawer) Alignment.BottomStart else Alignment.BottomEnd)
					.padding(start = EdgeX, end = EdgeX, bottom = with(LocalDensity.current) { barHeight.toDp() } + 12.dp)
					.focusRequester(focus.requester(PlayerFocus.SKIP))
					.onFocusChanged { if (it.isFocused) focus.last = PlayerFocus.SKIP },
			)

			Column(
				modifier = Modifier
					.align(Alignment.BottomStart)
					.then(cover.modifier())
					.onSizeChanged { barHeight = it.height }
					.fillMaxWidth(if (drawer) DRAWER_BAR_WIDTH else 1f)
					.padding(bottom = EdgeY),
			) {
				var rowShown = false
				if (showPage && !seekOnly) {
					val following = remember(entry) { session.following }
					val cards = if (item?.type == BaseItemKind.EPISODE || chapters.isEmpty()) following.map { (index, next) ->
						next.nextCard("$index", context, api, userPreferences) { session.playFromQueue(index) }
					} else emptyList()
					when {
						cards.isNotEmpty() -> {
							rowShown = true
							PlayerCardRow(stringResource(R.string.player_next_episode), cards, initial = 0, focusOnOpen = false, modifier = Modifier.padding(bottom = 6.dp))
						}
						chapters.isNotEmpty() -> {
							rowShown = true
							val current = remember(chapters) { chapterAt(chapters.map { it.startPositionTicks.ticks }, session.position) }
							PlayerCardRow(
								title = stringResource(R.string.lbl_chapters),
								cards = chapterCards(chapters, api, hidden, session.position) { state.playFrom(it) },
								initial = current,
								focusOnOpen = false,
								modifier = Modifier.padding(bottom = 6.dp),
							)
						}
					}
				}
				Column(
					verticalArrangement = Arrangement.spacedBy(8.dp),
					modifier = Modifier.padding(horizontal = EdgeX),
				) {
					if (live) LiveTimeline(session.liveTv, liveProgram)
					else PlayerTimeline(
						session = session,
						state = state,
						chapters = chapters,
						endsAt = endsAt,
						focusRequester = focus.requester(PlayerFocus.TIMELINE),
						onFocused = if (seekOnly) null else ({ focus.last = PlayerFocus.TIMELINE }),
						// Above it is the row of the page, or nothing: then it means away with the controls
						onUp = {
							when {
								rowShown -> false
								skippable != null -> focus.toSkip()
								else -> {
									state.hide()
									true
								}
							}
						},
						preview = { seek ->
							SeekPreview(seek, seekPicture(trickplay, item, source?.id, seek), hasPictures, chapterName(options, chapters, seek))
						},
					)
					Box(modifier = Modifier.alpha(if (seekOnly) 0f else 1f)) {
						if (seekOnly) Box(Modifier.heightIn(min = PlayerBarHeight))
						else PlayerButtonRow(barItems, options, paused, recording = recording.recording, focus = focus, onClick = ::onButton)
					}
				}
			}
		}

		Fading(
			visible = paused && !live && state.layer == PlayerLayer.NONE && options.pauseLook != PauseLook.NONE,
			transitions = motion.transitions,
		) {
			Shade(strength * 0.7f, whole = false, top = false)
			PlayerSlimPause(
				session = session,
				title = texts?.run { subtitle?.let { "$title · $it" } ?: title }.orEmpty(),
				modifier = Modifier.align(Alignment.BottomCenter).then(cover.modifier()).fillMaxWidth().padding(horizontal = EdgeX, vertical = EdgeY),
			)
		}

		Fading(visible = state.layer == PlayerLayer.CHAPTERS, transitions = motion.transitions) {
			Shade(strength, whole = false, top = false)
			val current = remember(chapters) { chapterAt(chapters.map { it.startPositionTicks.ticks }, session.position) }
			PlayerCardRow(
				title = stringResource(R.string.lbl_chapters),
				cards = chapterCards(chapters, api, hidden, session.position) { state.playFrom(it) },
				initial = current,
				focusOnOpen = true,
				modifier = Modifier.align(Alignment.BottomStart).then(cover.modifier()).padding(bottom = EdgeY),
			)
		}

		Fading(visible = state.skipOffered && state.layer == PlayerLayer.NONE && state.menu == null, transitions = motion.transitions) {
			// Kept while it fades: the offer itself is gone then
			val type = remember { session.offeredSegment?.type }
			SkipOffer(type, Modifier.align(Alignment.BottomEnd).padding(horizontal = EdgeX, vertical = 40.dp))
		}

		Fading(visible = state.layer == PlayerLayer.CHANNELS, transitions = motion.transitions) {
			Shade(strength, whole = false, top = false)
			LiveChannelRow(
				current = item?.id,
				onPick = { channel ->
					session.tune(channel)
					state.hide()
				},
				modifier = Modifier.align(Alignment.BottomStart).then(cover.modifier()).padding(bottom = EdgeY),
			)
		}

		Fading(visible = state.layer == PlayerLayer.SUBTITLE_SHIFT, transitions = motion.transitions) {
			SubtitleShiftBar(session.subtitleDelay, Modifier.align(Alignment.BottomCenter).then(cover.modifier()).padding(bottom = EdgeY))
		}

		Fading(visible = state.layer == PlayerLayer.AUDIO_SHIFT, transitions = motion.transitions) {
			AudioShiftBar(session.audioDelay, Modifier.align(Alignment.BottomCenter).then(cover.modifier()).padding(bottom = EdgeY))
		}

		if (state.infoVisible) PlaybackInfoOverlay(
			session = session,
			source = source,
			selectedAudio = session.tracks?.tracks?.collectAsState()?.value?.selectedAudio,
			modifier = Modifier.align(Alignment.TopStart).padding(start = EdgeX, top = 120.dp),
		)

		if (state.layer == PlayerLayer.GUIDE) LiveGuide(
			onTune = { channel ->
				session.tune(channel)
				state.hide()
			},
		)

		val recordRows = recordActions.map { action ->
			PlayerMenuRow(stringResource(requireNotNull(action.text)), icon = R.drawable.ic_record) {
				recording.run(action)
				state.closeMenu()
			}
		}
		state.menu?.let { menu ->
			PlayerMenuPanel(
				menu = menu,
				rows = playerMenuRows(menu, menuItems, session, state, zoom, chapters, recordRows, search, ::onButton),
				drawer = drawer,
				onLeft = state::closeMenus,
				about = if (menu == PlayerMenu.SUBTITLE_SEARCH) subtitleLanguageName(context, search.language) else "",
				firstRow = if (menu == PlayerMenu.SUBTITLE_SEARCH && search.results is SubtitleResults.Found) 1 else 0,
				modifier = if (drawer) Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(DRAWER_WIDTH)
				else Modifier.align(Alignment.BottomEnd).padding(end = EdgeX, bottom = 92.dp).width(if (menu == PlayerMenu.SUBTITLE_SEARCH) 460.dp else 340.dp).heightIn(max = 380.dp),
			)
		}

		Buffering(buffering && state.seek == null)
	}
}

/** What the bar shows; no state of its own, it is written while composing what reads it. */
private class BarLook(var seekOnly: Boolean = false, var page: Boolean = false)

@Composable
private fun BoxScope.Fading(visible: Boolean, transitions: Boolean, content: @Composable BoxScope.() -> Unit) = AnimatedVisibility(
	visible = visible,
	enter = fadeIn(if (transitions) tween(FADE_MS) else snap()),
	exit = fadeOut(if (transitions) tween(FADE_MS) else snap()),
	modifier = Modifier.matchParentSize(),
) {
	Box(modifier = Modifier.fillMaxSize(), content = content)
}

/** Darkens the picture where the controls lie on it, or with [whole] all of it. */
@Composable
private fun BoxScope.Shade(strength: Float, whole: Boolean, top: Boolean) = Box(
	modifier = Modifier.matchParentSize().drawBehind {
		val color = EphyroColors.Background
		if (whole) return@drawBehind drawRect(color, alpha = strength)
		val bottomHeight = size.height * BOTTOM_SHADE
		drawRect(
			brush = Brush.verticalGradient(listOf(Color.Transparent, color.copy(alpha = strength)), startY = size.height - bottomHeight, endY = size.height),
			topLeft = Offset(0f, size.height - bottomHeight),
			size = Size(size.width, bottomHeight),
		)
		if (top) drawRect(
			brush = Brush.verticalGradient(listOf(color.copy(alpha = strength), Color.Transparent), startY = 0f, endY = size.height * TOP_SHADE),
			size = Size(size.width, size.height * TOP_SHADE),
		)
	},
)

/** Only when it takes a while: every jump waits for a moment. */
@Composable
private fun BoxScope.Buffering(waiting: Boolean) {
	var shown by remember { mutableStateOf(false) }
	LaunchedEffect(waiting) {
		if (waiting) delay(BUFFERING_DELAY_MS)
		shown = waiting
	}
	if (shown) CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
}

/** "endet um 22:41", kept right while the video is paused. */
@Composable
private fun rememberEndText(session: PlayerSession, paused: Boolean, visible: Boolean) = LocalContext.current.let { context ->
	val speed by session.playbackManager.state.speed.collectAsState()
	produceState("", session, paused, visible, speed, session.item?.id) {
		while (visible) {
			val duration = session.duration
			value = if (duration <= kotlin.time.Duration.ZERO) "" else context.getString(
				R.string.player_ends_at,
				context.getTimeFormatter().format(endTime(LocalDateTime.now(), session.position, duration, speed)),
			)
			delay(ENDS_UPDATE_MS)
		}
	}
}

@Composable
private fun seekPicture(trickplay: TrickplayPictures, item: BaseItemDto?, source: String?, seek: PlayerSeek): Painter? {
	// The one before stays until the next is there
	var picture by remember(item?.id) { mutableStateOf<Painter?>(null) }
	val size = with(LocalDensity.current) { IntSize(PreviewWidth.roundToPx(), PreviewHeight.roundToPx()) }
	LaunchedEffect(item?.id, seek.target) { trickplay.at(item, source, seek.target, size)?.let { picture = it } }
	return picture
}

private fun chapterName(options: PlayerControlOptions, chapters: List<ChapterItemInfo>, seek: PlayerSeek): String? {
	if (options.chapterMarks != PlayerChapterMarks.NOTCHES_PREVIEW) return null
	return chapters.getOrNull(chapterAt(chapters.map { it.startPositionTicks.ticks }, seek.target))?.name
}

/** The chapters; of an episode with [hidden] pictures only those already seen show one. */
private fun chapterCards(
	chapters: List<ChapterItemInfo>,
	api: ApiClient,
	hidden: Boolean,
	position: kotlin.time.Duration,
	onPick: (kotlin.time.Duration) -> Unit,
) = chapters.mapIndexed { index, chapter ->
	val start = chapter.startPositionTicks.ticks
	PlayerCard(
		key = "$index",
		image = chapter.image?.takeIf { !hidden || start <= position }?.getUrl(api, maxWidth = CARD_IMAGE_WIDTH),
		title = chapter.name.orEmpty(),
		caption = formatPosition(start),
		placeholder = R.drawable.ic_select_chapter,
		onClick = { onPick(start) },
	)
}

private fun BaseItemDto.nextCard(key: String, context: android.content.Context, api: ApiClient, userPreferences: UserPreferences, onPick: () -> Unit): PlayerCard {
	val image = if (userPreferences.hidesSpoilersOf(this)) spoilerFreeImage(wide = true) else itemImages[ImageType.PRIMARY]
	return PlayerCard(
		key = key,
		image = image?.getUrl(api, maxWidth = CARD_IMAGE_WIDTH),
		title = name.orEmpty(),
		caption = getSeasonEpisodeName(context),
		placeholder = R.drawable.ic_clapperboard,
		onClick = onPick,
	)
}
