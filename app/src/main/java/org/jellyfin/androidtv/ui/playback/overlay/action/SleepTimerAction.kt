package org.jellyfin.androidtv.ui.playback.overlay.action

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.PopupMenu
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.SleepTimer
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue
import org.jellyfin.androidtv.ui.playback.overlay.VideoPlayerAdapter
import org.jellyfin.androidtv.util.popupMenu

class SleepTimerAction(
	context: Context,
	private val customPlaybackTransportControlGlue: CustomPlaybackTransportControlGlue,
) : CustomAction(context, customPlaybackTransportControlGlue) {
	private var popup: PopupMenu? = null

	init {
		initializeWithIcon(R.drawable.ic_sleep_timer)
	}

	override fun handleClickAction(
		playbackController: PlaybackController,
		videoPlayerAdapter: VideoPlayerAdapter,
		context: Context,
		view: View,
	) {
		videoPlayerAdapter.leanbackOverlayFragment.setFading(false)
		dismissPopup()

		val currentItemId = playbackController.currentlyPlayingItem?.id
		popup = popupMenu(context, view, Gravity.END) {
			item(context.getString(R.string.sleep_timer_off)) {
				SleepTimer.clear()
				customPlaybackTransportControlGlue.updateSleepTimer()
			}.apply {
				isChecked = !SleepTimer.isActive
			}

			for (minutes in SleepTimer.CHOICES_MINUTES) {
				item(context.getString(R.string.sleep_timer_minutes, minutes)) {
					SleepTimer.start(minutes)
					customPlaybackTransportControlGlue.updateSleepTimer()
				}
			}

			if (currentItemId != null) {
				item(context.getString(R.string.sleep_timer_end_of_item)) {
					SleepTimer.stopAtEndOf(currentItemId)
					customPlaybackTransportControlGlue.updateSleepTimer()
				}.apply {
					isChecked = SleepTimer.endOfItemId == currentItemId
				}
			}
		}
		popup?.menu?.setGroupCheckable(0, true, true)
		popup?.setOnDismissListener {
			videoPlayerAdapter.leanbackOverlayFragment.setFading(true)
			popup = null
		}
		popup?.show()
	}

	fun dismissPopup() {
		popup?.dismiss()
	}
}
