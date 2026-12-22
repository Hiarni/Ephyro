package org.jellyfin.androidtv.ui.player.base

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.jellyfin.androidtv.preference.constant.ZoomMode
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.ui.PlayerSubtitleView
import org.koin.compose.koinInject

/**
 * The subtitles of the player. They lie on the picture, so [zoomMode] applies to them too, like in the legacy player.
 */
@Composable
fun PlayerSubtitles(
	modifier: Modifier = Modifier,
	playbackManager: PlaybackManager = koinInject(),
	zoomMode: ZoomMode = ZoomMode.FIT,
) {
	val videoSize by playbackManager.state.videoSize.collectAsState()

	AndroidView(
		factory = { context -> PlayerSubtitleView(context) },
		modifier = modifier.videoPicture(videoSize.aspectRatio, zoomMode),
		update = { view ->
			view.playbackManager = playbackManager
		}
	)
}
