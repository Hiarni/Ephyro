package org.jellyfin.androidtv.ui.player.video

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.ui.base.BaseScreen
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.androidtv.ui.playback.awaitStartEntry
import org.jellyfin.androidtv.ui.playback.syncCurrentMediaPosition
import org.jellyfin.androidtv.ui.playback.toVideoQueueStart
import org.jellyfin.androidtv.ui.playback.rewrite.RewriteMediaManager
import org.jellyfin.androidtv.util.coil.releaseImageMemory
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.android.ext.android.inject
import timber.log.Timber
import kotlin.time.Duration.Companion.milliseconds

class VideoPlayerFragment : Fragment() {
	companion object {
		const val EXTRA_POSITION: String = "position"
	}

	private val videoQueueManager by inject<VideoQueueManager>()
	private val playbackManager by inject<PlaybackManager>()
	private val api by inject<ApiClient>()

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		releaseImageMemory()

		// Create a queue from the items added to the legacy video queue, starting at the chosen item
		val start = videoQueueManager.toVideoQueueStart()
		val queueSupplier = RewriteMediaManager.BaseItemQueueSupplier(api, start.items, false)
		Timber.i("Created a queue with ${queueSupplier.items.size} items, starting at ${start.startIndex}")

		// Set position once the start entry is in the backend: seeking right away acted on the item that played before. Plain Main
		// (not immediate) so the seek runs after the backend finished switching to the entry, which resets it to the start.
		arguments?.getInt(EXTRA_POSITION)?.takeIf { it > 0 }?.milliseconds?.let { position ->
			lifecycleScope.launch(Dispatchers.Main) {
				playbackManager.state.backendEvents.awaitStartEntry { entry ->
					entry === playbackManager.queue.entry.value && playbackManager.queue.entryIndex.value == start.startIndex
				}
				playbackManager.state.seek(position)
			}
		}

		playbackManager.queue.clear()
		playbackManager.queue.addSupplier(queueSupplier, start.startIndex)

		// Keep the legacy queue position on the playing entry, as long as the queue is still this one
		lifecycleScope.launch {
			playbackManager.queue.entryIndex.collect { index ->
				if (playbackManager.queue.getSuppliers().any { it === queueSupplier }) {
					videoQueueManager.syncCurrentMediaPosition(start.items, index)
				}
			}
		}

		// Pause player until the initial resume
		playbackManager.state.pause()
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	) = content {
		BaseScreen {
			VideoPlayerScreen()
		}
	}

	override fun onPause() {
		super.onPause()

		playbackManager.state.pause()
	}

	override fun onResume() {
		super.onResume()

		playbackManager.state.unpause()
	}

	override fun onStop() {
		super.onStop()

		playbackManager.state.stop()
	}
}
