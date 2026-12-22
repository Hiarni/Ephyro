package org.jellyfin.androidtv.ui.player.base

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.jellyfin.androidtv.preference.constant.ZoomMode
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.ui.PlayerSurfaceView
import org.koin.compose.koinInject

/**
 * The video of the player. It takes all the space it gets and shows the picture in it according to [zoomMode].
 */
@Composable
fun PlayerSurface(
	modifier: Modifier = Modifier,
	playbackManager: PlaybackManager = koinInject(),
	zoomMode: ZoomMode = ZoomMode.FIT,
) {
	val videoSize by playbackManager.state.videoSize.collectAsState()

	AndroidView(
		factory = { context -> PlayerSurfaceView(context) },
		modifier = modifier.videoPicture(videoSize.aspectRatio, zoomMode),
		update = { view ->
			view.playbackManager = playbackManager
		}
	)
}
