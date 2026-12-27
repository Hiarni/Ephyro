package org.jellyfin.androidtv.ui.tv.guide

import androidx.compose.runtime.Composable
import androidx.lifecycle.lifecycleScope
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.ui.navigation.page.Page
import org.jellyfin.androidtv.ui.navigation.page.PageHost
import org.jellyfin.androidtv.util.PlaybackHelper
import org.koin.core.component.inject

/** The page with the guide of live TV. */
class LiveTvGuidePage(host: PageHost) : Page(host) {
	private val model by viewModel<LiveTvGuideViewModel>()
	private val playbackHelper by inject<PlaybackHelper>()
	private val backgroundService by inject<BackgroundService>()
	private val guide by lazy {
		LiveTvGuide(model, lifecycleScope, tune = { channel -> playbackHelper.retrieveAndPlay(channel, false, context) })
	}

	override fun onResume() {
		backgroundService.clearBackgrounds()
		model.onResumed()
	}

	override fun onPause() {
		guide.closeWindows()
		model.onPaused()
	}

	@Composable
	override fun Content() = guide.Content()
}
