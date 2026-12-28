package org.jellyfin.androidtv.ui.player.base

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.jellyfin.androidtv.preference.constant.ZoomMode
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.ui.PlayerSubtitleView
import org.koin.compose.koinInject

/** Not higher than this, whatever covers the picture. */
private const val MIN_FREE_HEIGHT = 0.3f

/**
 * The subtitles of the player. They lie on the picture, so [zoomMode] applies to them too, like in the legacy player.
 */
@Composable
fun PlayerSubtitles(
	modifier: Modifier = Modifier,
	playbackManager: PlaybackManager = koinInject(),
	zoomMode: ZoomMode = ZoomMode.FIT,
	/** Where the controls begin, in pixels from the top of the screen: the subtitles stay above it. */
	freeUntil: Float = Float.POSITIVE_INFINITY,
) {
	var top by remember { mutableFloatStateOf(0f) }
	val gap = with(LocalDensity.current) { 8.dp.toPx() }
	val videoSize by playbackManager.state.videoSize.collectAsState()

	AndroidView(
		factory = { context -> PlayerSubtitleView(context) },
		modifier = modifier.videoPicture(videoSize.aspectRatio, zoomMode).onGloballyPositioned { top = it.positionInRoot().y },
		update = { view ->
			view.playbackManager = playbackManager
			view.freeHeight = if (view.height == 0) 1f else ((freeUntil - gap - top) / view.height).coerceIn(MIN_FREE_HEIGHT, 1f)
		}
	)
}
