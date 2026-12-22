package org.jellyfin.androidtv.ui.tv.card

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import coil3.ImageLoader
import java.util.UUID
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.focus.FocusFrameLook
import org.jellyfin.androidtv.ui.base.focus.FocusFrameSettings
import org.jellyfin.design.Tokens
import org.koin.compose.koinInject

/**
 * What every card of a screen shares, read once per screen instead of once per card: the image loader, the cover
 * shape, light mode, the focus frame and the [CardArtwork] the cards draw. Static on purpose: changing it rebuilds the
 * screen's cards, which only happens with a setting. The focus frame is a state of its own instead, read only by the
 * focused card while it draws, so a new frame shows at once without rebuilding anything.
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
)

private val DefaultFocusFrame: State<FocusFrameLook> = mutableStateOf(FocusFrameLook.Default)

/** Heights of one title and one subtitle line below row cards, measured once, so cards reserve their text space. */
data class CardLineHeights(val title: Dp = 16.dp, val subtitle: Dp = 13.dp)

/**
 * Everything a card draws besides its cover, prepared once per screen: the badge icons as small bitmaps (a vector icon
 * per card would compose a vector painter for every card), colours, sizes in pixels and the measured badge numbers.
 */
@Stable
class CardArtwork(
	val watched: ImageBitmap?,
	val favorite: ImageBitmap?,
	val recordSingle: ImageBitmap?,
	val recordSeries: ImageBitmap?,
	val badgeColor: Color,
	val onBadgeColor: Color,
	val progressBackground: Color,
	val progressFill: Color,
	val surface: Color,
	/** Inner spacing of the overlay (spaceXs) in pixels. */
	val space: Float,
	val badgeSize: Float,
	val iconSize: Float,
	val progressHeight: Float,
	private val textMeasurer: TextMeasurer,
	private val badgeStyle: TextStyle,
	private val density: Density,
) {
	private val numbers = HashMap<Int, TextLayoutResult>()

	/** The measured number of a badge; cached, a screen only shows a few different counts. Main thread only. */
	fun badgeNumber(count: Int): TextLayoutResult = numbers.getOrPut(count) {
		textMeasurer.measure(count.toString(), badgeStyle, density = density)
	}
}

/**
 * The item that plays right now and its progress, for the live progress bar of its card. Cards only compare
 * [playingId] (changes when the item changes), the progress is read in the draw phase of that single card.
 */
@Stable
class NowPlayingState {
	internal val playingId = mutableStateOf<UUID?>(null)
	internal val progress = mutableFloatStateOf(0f)

	val playingIdState: State<UUID?> get() = playingId

	fun update(id: UUID?, progress: Float) {
		if (playingId.value != id) playingId.value = id
		this.progress.floatValue = progress
	}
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

private val BadgeSize = 24.dp
private val IconSize = 24.dp
private val WatchedIconSize = 12.dp
private val ProgressHeight = 4.dp

/** Provides the [CardEnvironment] for the cards below, from the current settings. */
@Composable
fun ProvideCardEnvironment(
	nowPlaying: NowPlayingState = remember { NowPlayingState() },
	content: @Composable () -> Unit,
) {
	val context = LocalContext.current
	val imageLoader = koinInject<ImageLoader>()
	val userPreferences = koinInject<UserPreferences>()
	val focusFrame = koinInject<FocusFrameSettings>().look
	val rounded = remember { userPreferences[UserPreferences.coverRoundedCorners] }
	val lightMode = remember { userPreferences[UserPreferences.lightModeEnabled] }
	val shape = if (rounded) JellyfinTheme.shapes.medium else RoundedCornerShape(0.dp)
	val textMeasurer = rememberTextMeasurer(cacheSize = 0)
	val density = LocalDensity.current
	val baseStyle = JellyfinTheme.typography.default
	val badgeStyle = JellyfinTheme.typography.badge
	val colors = JellyfinTheme.colorScheme
	val lineHeights = remember(textMeasurer, density, baseStyle) {
		with(density) {
			CardLineHeights(
				title = textMeasurer.measure("Ag", baseStyle.copy(fontSize = 12.sp)).size.height.toDp(),
				subtitle = textMeasurer.measure("Ag", baseStyle.copy(fontSize = 10.sp)).size.height.toDp(),
			)
		}
	}
	val artwork = remember(context, density, colors, badgeStyle, textMeasurer) {
		with(density) {
			CardArtwork(
				watched = context.iconBitmap(R.drawable.ic_watch, WatchedIconSize.roundToPx(), colors.onBadge),
				favorite = context.iconBitmap(R.drawable.ic_heart, IconSize.roundToPx(), Tokens.Color.colorRed500),
				recordSingle = context.iconBitmap(R.drawable.ic_record_series, IconSize.roundToPx(), Tokens.Color.colorGrey100),
				recordSeries = context.iconBitmap(R.drawable.ic_record_series, IconSize.roundToPx(), Tokens.Color.colorRed600),
				badgeColor = colors.badge,
				onBadgeColor = colors.onBadge,
				progressBackground = colors.rangeControlBackground,
				progressFill = colors.rangeControlFill,
				surface = colors.surface,
				space = Tokens.Space.spaceXs.toPx(),
				badgeSize = BadgeSize.toPx(),
				iconSize = IconSize.toPx(),
				progressHeight = ProgressHeight.toPx(),
				textMeasurer = textMeasurer,
				badgeStyle = badgeStyle.copy(color = colors.onBadge),
				density = density,
			)
		}
	}
	val appContext = context.applicationContext
	val environment = remember(appContext, imageLoader, shape, lightMode, nowPlaying, lineHeights, artwork, focusFrame) {
		CardEnvironment(appContext, imageLoader, shape, lightMode, nowPlaying, lineHeights, artwork, focusFrame)
	}
	CompositionLocalProvider(LocalCardEnvironment provides environment, content = content)
}

private fun Context.iconBitmap(@DrawableRes res: Int, sizePx: Int, tint: Color): ImageBitmap? {
	val drawable = ContextCompat.getDrawable(this, res)?.mutate() ?: return null
	drawable.setTint(tint.toArgb())
	return drawable.toBitmap(sizePx, sizePx).asImageBitmap()
}
