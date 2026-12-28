package org.jellyfin.androidtv.ui.tv.card

import android.content.Context
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.ImageLoader
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.badge.CardBadgeArt
import org.jellyfin.androidtv.ui.base.badge.CardBadgeLook
import org.jellyfin.androidtv.ui.base.badge.CardBadgeSettings
import org.jellyfin.androidtv.ui.base.badge.cardBadgeArt
import org.jellyfin.androidtv.ui.base.focus.FocusFrameLook
import org.jellyfin.androidtv.ui.base.focus.FocusFrameSettings
import org.jellyfin.androidtv.ui.base.motion.Motion
import org.jellyfin.androidtv.ui.base.motion.MotionSettings
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.mediastream.mediaStream
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.model.PositionInfo
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.sdk.model.api.MediaType
import org.koin.compose.koinInject
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * What every card of a screen shares, read once per screen instead of once per card: the image loader, the cover
 * shape, light mode, the focus frame, the badges and the [CardArtwork] the cards draw. Static on purpose: changing it
 * rebuilds the screen's cards, which only happens with a setting. The focus frame and the badges are states of their
 * own instead, read by the cards while they draw (the frame only by the focused one), so a new setting shows at once
 * without rebuilding anything.
 */
@Stable
class CardEnvironment(
	val context: Context?,
	val imageLoader: ImageLoader?,
	val coverShape: CornerBasedShape,
	val lightMode: Boolean,
	val nowPlaying: NowPlayingState,
	val lineHeights: CardLineHeights = CardLineHeights(),
	val artwork: CardArtwork? = null,
	val focusFrame: State<FocusFrameLook> = DefaultFocusFrame,
	val badges: State<CardBadgeLook> = DefaultBadges,
	/** How far the focused card grows and whether it does so softly. */
	val motion: Motion = Motion(),
) {
	fun shape(model: CardModel): CornerBasedShape = if (model.round) CircleShape else coverShape
}

private val DefaultFocusFrame: State<FocusFrameLook> = mutableStateOf(FocusFrameLook.Default)
private val DefaultBadges: State<CardBadgeLook> = mutableStateOf(CardBadgeLook.Default)

/** Heights of one title and one subtitle line below row cards, measured once, so cards reserve their text space. */
data class CardLineHeights(val title: Dp = 16.dp, val subtitle: Dp = 13.dp)

/**
 * Everything a card draws besides its cover, prepared once per screen: the badge art shared by all cards of the app
 * (icons as small bitmaps instead of a vector painter per card, measured numbers) and the track of the progress bar.
 */
@Stable
class CardArtwork(
	val badges: CardBadgeArt,
	val progressBackground: Color,
)

/**
 * The item that plays right now and its progress, for the live progress bar of its card. Cards only compare
 * [playingId] (changes when the item changes), the progress is read in the draw phase of that single card.
 */
@Stable
class NowPlayingState {
	internal val playingId = mutableStateOf<UUID?>(null)
	internal val progress = mutableFloatStateOf(Float.NaN)

	/** [progress] is NaN while it is not known. */
	fun update(id: UUID?, progress: Float) {
		if (playingId.value != id) playingId.value = id
		this.progress.floatValue = progress
	}
}

/** The song that plays right now and how far it is, null and NaN without one. Also when paused: jumps show from here. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun nowPlayingProgress(
	entry: Flow<QueueEntry?>,
	playState: Flow<PlayState>,
	position: () -> PositionInfo,
): Flow<Pair<UUID?, Float>> = combine(entry, playState, ::Pair).transformLatest { (entry, playState) ->
	val song = entry?.baseItem?.takeIf { it.mediaType == MediaType.AUDIO && playState != PlayState.STOPPED }
	do {
		// Until the song has its stream the position is that of the one before
		val info = if (song != null && entry.mediaStream != null) position() else PositionInfo.EMPTY
		emit(song?.id to if (info.duration > Duration.ZERO) (info.active / info.duration).toFloat() else Float.NaN)
		delay(NOW_PLAYING_POLL)
	} while (song != null && playState != PlayState.ERROR)
}.distinctUntilChanged()

private val NOW_PLAYING_POLL = 1.seconds

/** Follows the music while the screen is shown. */
@Composable
private fun rememberNowPlaying(): NowPlayingState {
	val playbackManager = koinInject<PlaybackManager>()
	val lifecycle = LocalLifecycleOwner.current.lifecycle
	val state = remember { NowPlayingState() }
	LaunchedEffect(playbackManager, lifecycle) {
		lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
			nowPlayingProgress(playbackManager.queue.entry, playbackManager.state.playState) { playbackManager.state.positionInfo }
				.collect { (id, progress) -> state.update(id, progress) }
		}
	}
	return state
}

val LocalCardEnvironment = staticCompositionLocalOf {
	CardEnvironment(
		context = null,
		imageLoader = null,
		coverShape = RoundedCornerShape(0.dp),
		lightMode = false,
		nowPlaying = NowPlayingState(),
	)
}

/** Provides the [CardEnvironment] for the cards below, from the current settings. */
@Composable
fun ProvideCardEnvironment(
	nowPlaying: NowPlayingState = rememberNowPlaying(),
	content: @Composable () -> Unit,
) {
	val context = LocalContext.current
	val imageLoader = koinInject<ImageLoader>()
	val userPreferences = koinInject<UserPreferences>()
	val focusFrame = koinInject<FocusFrameSettings>().look
	val badges = koinInject<CardBadgeSettings>().look
	val motion by koinInject<MotionSettings>().motion
	val rounded = remember { userPreferences[UserPreferences.coverRoundedCorners] }
	val lightMode = remember { userPreferences[UserPreferences.lightModeEnabled] }
	val shape = if (rounded) JellyfinTheme.shapes.medium else RoundedCornerShape(0.dp)
	val textMeasurer = rememberTextMeasurer(cacheSize = 0)
	val density = LocalDensity.current
	val baseStyle = JellyfinTheme.typography.default
	val colors = JellyfinTheme.colorScheme
	val lineHeights = remember(textMeasurer, density, baseStyle) {
		with(density) {
			CardLineHeights(
				title = textMeasurer.measure("Ag", baseStyle.copy(fontSize = 12.sp)).size.height.toDp(),
				subtitle = textMeasurer.measure("Ag", baseStyle.copy(fontSize = 10.sp)).size.height.toDp(),
			)
		}
	}
	val artwork = remember(context, density, colors) {
		CardArtwork(badges = cardBadgeArt(context, density), progressBackground = colors.rangeControlBackground)
	}
	val appContext = context.applicationContext
	val environment = remember(appContext, imageLoader, shape, lightMode, nowPlaying, lineHeights, artwork, focusFrame, badges, motion) {
		CardEnvironment(appContext, imageLoader, shape, lightMode, nowPlaying, lineHeights, artwork, focusFrame, badges, motion)
	}
	CompositionLocalProvider(LocalCardEnvironment provides environment, content = content)
}
