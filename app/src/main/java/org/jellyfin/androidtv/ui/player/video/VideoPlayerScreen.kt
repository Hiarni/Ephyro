package org.jellyfin.androidtv.ui.player.video

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.ScreensaverLock
import org.jellyfin.androidtv.ui.player.base.PlayerSubtitles
import org.jellyfin.androidtv.ui.player.base.PlayerSurface
import org.jellyfin.androidtv.ui.player.base.rememberPlayerZoomState
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.androidtv.util.PlaybackHelper
import org.koin.compose.koinInject

@Composable
fun VideoPlayerScreen(onClose: () -> Unit) {
	val playbackManager = koinInject<PlaybackManager>()
	val userPreferences = koinInject<UserPreferences>()
	val backgroundService = koinInject<BackgroundService>()
	LaunchedEffect(backgroundService) { backgroundService.clearBackgrounds() }

	val scope = rememberCoroutineScope()
	val context = LocalContext.current
	val playbackHelper = koinInject<PlaybackHelper>()
	val session = remember { PlayerSession(playbackManager, userPreferences, scope, onClose) { playbackHelper.retrieveAndPlay(it, false, context) } }
	val controls = remember { PlayerControlState(session, PlayerControlOptions.of(userPreferences), scope) }
	val zoom = rememberPlayerZoomState()
	val cover = remember { PictureCover() }

	val playState by playbackManager.state.playState.collectAsState()
	val buffering by playbackManager.state.buffering.collectAsState()
	ScreensaverLock(enabled = playState == PlayState.PLAYING || buffering)

	Box(modifier = Modifier.background(Color.Black).fillMaxSize()) {
		val picture = if (controls.layer != PlayerLayer.GUIDE) Modifier.fillMaxSize() else Modifier
			.align(Alignment.TopEnd)
			.padding(GuideVideoInset)
			.size(GuideVideoWidth, GuideVideoHeight)
		PlayerSurface(playbackManager = playbackManager, zoomMode = zoom.mode, modifier = picture)
		// Below the controls: what they say must stay readable
		PlayerSubtitles(playbackManager = playbackManager, zoomMode = zoom.mode, freeUntil = cover.top, modifier = picture)
		VideoPlayerControls(session = session, state = controls, zoom = zoom, cover = cover)
	}
}
