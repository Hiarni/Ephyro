package org.jellyfin.androidtv.ui.playback.overlay

import android.os.Handler
import android.os.Looper
import androidx.leanback.app.PlaybackSupportFragment
import androidx.leanback.app.PlaybackSupportFragmentGlueHost
import androidx.leanback.widget.Action
import androidx.leanback.widget.OnActionClickedListener
import androidx.leanback.widget.PlaybackSeekDataProvider
import androidx.leanback.widget.PlaybackSeekUi
import org.jellyfin.androidtv.ui.playback.overlay.action.CustomAction

class CustomPlaybackFragmentGlueHost(
	private val fragment: PlaybackSupportFragment,
) : PlaybackSupportFragmentGlueHost(fragment) {
	/**
	 * True while the user moves along the seek bar. Leanback pauses playback for that and resumes only
	 * when the seek is confirmed with OK or cancelled with back.
	 */
	var isSeeking = false
		private set

	/** Runs when the user stops moving along the seek bar for a moment, to confirm the new position. */
	var onSeekIdle: Runnable? = null

	private val handler = Handler(Looper.getMainLooper())

	private fun restartIdleTimer() {
		val idle = onSeekIdle ?: return
		handler.removeCallbacks(idle)
		handler.postDelayed(idle, SEEK_IDLE_CONFIRM_MS)
	}

	private fun stopIdleTimer() {
		onSeekIdle?.let(handler::removeCallbacks)
	}

	override fun setPlaybackSeekUiClient(client: PlaybackSeekUi.Client?) {
		isSeeking = false
		stopIdleTimer()
		if (client == null) {
			super.setPlaybackSeekUiClient(null)
			return
		}

		super.setPlaybackSeekUiClient(object : PlaybackSeekUi.Client() {
			override fun isSeekEnabled(): Boolean = client.isSeekEnabled
			override fun getPlaybackSeekDataProvider(): PlaybackSeekDataProvider? = client.playbackSeekDataProvider
			override fun onSeekPositionChanged(pos: Long) {
				client.onSeekPositionChanged(pos)
				restartIdleTimer()
			}

			override fun onSeekStarted() {
				isSeeking = true
				client.onSeekStarted()
				restartIdleTimer()
			}

			override fun onSeekFinished(cancelled: Boolean) {
				isSeeking = false
				stopIdleTimer()
				client.onSeekFinished(cancelled)
			}
		})
	}

	override fun setOnActionClickedListener(listener: OnActionClickedListener?) {
		if (listener == null) {
			fragment.setOnPlaybackItemViewClickedListener(null)
			return
		}

		fragment.setOnPlaybackItemViewClickedListener { itemViewHolder, item, _, _ ->
			// Call our custom function and pass the view instance
			if (item is CustomAction) item.onCustomActionClicked(itemViewHolder.view)
			if (item is Action) listener.onActionClicked(item)
		}
	}

	private companion object {
		const val SEEK_IDLE_CONFIRM_MS = 4_000L
	}
}
