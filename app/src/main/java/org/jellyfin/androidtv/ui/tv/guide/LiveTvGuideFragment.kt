package org.jellyfin.androidtv.ui.tv.guide

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import androidx.lifecycle.lifecycleScope
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.util.PlaybackHelper
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

/** The page with the guide of live TV. */
class LiveTvGuideFragment : Fragment() {
	private val model by viewModel<LiveTvGuideViewModel>()
	private val playbackHelper by inject<PlaybackHelper>()
	private val backgroundService by inject<BackgroundService>()
	private val guide by lazy {
		LiveTvGuide(model, lifecycleScope, tune = { channel -> playbackHelper.retrieveAndPlay(channel, false, requireContext()) })
	}

	override fun onResume() {
		super.onResume()
		backgroundService.clearBackgrounds()
		model.onResumed()
	}

	override fun onPause() {
		super.onPause()
		guide.closeWindows()
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
		JellyfinTheme { guide.Content() }
	}
}
