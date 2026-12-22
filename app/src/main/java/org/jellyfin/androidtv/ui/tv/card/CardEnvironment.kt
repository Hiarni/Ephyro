package org.jellyfin.androidtv.ui.tv.card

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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.koin.compose.koinInject
import java.util.UUID

/**
 * What every card of a screen shares, read once per screen instead of once per card: the image loader, the cover
 * shape and light mode. Static on purpose: changing it rebuilds the screen's cards, which only happens with a setting.
 */
@Stable
class CardEnvironment(
	val imageLoader: ImageLoader?,
	val coverShape: CornerBasedShape,
	val lightMode: Boolean,
	val nowPlaying: NowPlayingState,
	val lineHeights: CardLineHeights = CardLineHeights(),
)

/** Heights of one title and one subtitle line below row cards, measured once, so cards reserve their text space. */
data class CardLineHeights(val title: Dp = 16.dp, val subtitle: Dp = 13.dp)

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
		imageLoader = null,
		coverShape = RoundedCornerShape(0.dp),
		lightMode = false,
		nowPlaying = NowPlayingState(),
	)
}

/** Provides the [CardEnvironment] for the cards below, from the current settings. */
@Composable
fun ProvideCardEnvironment(
	nowPlaying: NowPlayingState = remember { NowPlayingState() },
	content: @Composable () -> Unit,
) {
	val imageLoader = koinInject<ImageLoader>()
	val userPreferences = koinInject<UserPreferences>()
	val rounded = remember { userPreferences[UserPreferences.coverRoundedCorners] }
	val lightMode = remember { userPreferences[UserPreferences.lightModeEnabled] }
	val shape = if (rounded) JellyfinTheme.shapes.medium else RoundedCornerShape(0.dp)
	val textMeasurer = rememberTextMeasurer(cacheSize = 0)
	val density = LocalDensity.current
	val baseStyle = JellyfinTheme.typography.default
	val lineHeights = remember(textMeasurer, density, baseStyle) {
		with(density) {
			CardLineHeights(
				title = textMeasurer.measure("Ag", baseStyle.copy(fontSize = 12.sp)).size.height.toDp(),
				subtitle = textMeasurer.measure("Ag", baseStyle.copy(fontSize = 10.sp)).size.height.toDp(),
			)
		}
	}
	val environment = remember(imageLoader, shape, lightMode, nowPlaying, lineHeights) {
		CardEnvironment(imageLoader, shape, lightMode, nowPlaying, lineHeights)
	}
	CompositionLocalProvider(LocalCardEnvironment provides environment, content = content)
}
