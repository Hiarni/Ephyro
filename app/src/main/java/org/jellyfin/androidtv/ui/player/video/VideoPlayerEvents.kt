package org.jellyfin.androidtv.ui.player.video

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.describeTranscodeReasons
import org.jellyfin.playback.jellyfin.playbackevent.PlaybackEvent
import org.jellyfin.playback.jellyfin.playbackevent.StreamFailure

/** Whether the player closes with this event: nothing plays anymore and nothing will. */
val PlaybackEvent.closesPlayer: Boolean
	get() = when (this) {
		is PlaybackEvent.TooManyErrors,
		is PlaybackEvent.StreamFailed -> true

		is PlaybackEvent.Retrying,
		is PlaybackEvent.TranscodeNotice -> false
	}

/** The legacy player's text for a stream that can't be played. */
@get:StringRes
val StreamFailure.message: Int
	get() = when (this) {
		StreamFailure.NOT_ALLOWED -> R.string.msg_playback_not_allowed
		StreamFailure.NO_COMPATIBLE_STREAM -> R.string.msg_playback_incompatible
		StreamFailure.RATE_LIMIT_EXCEEDED -> R.string.msg_playback_restricted
		StreamFailure.UNKNOWN -> R.string.msg_cannot_play
	}

/**
 * Acts on the [PlaybackEvent]s of the new player with the legacy player's texts: shows them as toasts and closes the player when
 * playback is over. [context] is the player's activity, [close] leaves the player and is called once at most.
 */
class VideoPlayerEventHandler(
	private val context: Context,
	private val close: () -> Unit,
) {
	private var closed = false

	fun onEvent(event: PlaybackEvent) {
		// What arrives while leaving belongs to a player that is gone
		if (closed) return

		when (event) {
			is PlaybackEvent.Retrying -> showToast(if (event.liveDirectFailed) R.string.msg_error_live_stream else R.string.player_error)
			is PlaybackEvent.TooManyErrors -> showToast(R.string.too_many_errors)
			is PlaybackEvent.StreamFailed -> showToast(event.reason.message)

			// With "Always" the server only reports that direct play was turned off: name the setting instead
			is PlaybackEvent.TranscodeNotice -> showToast(
				if (event.bySetting) context.getString(R.string.transcode_notice, context.getString(R.string.transcode_reason_setting))
				else describeTranscodeReasons(context, event.reasons)
			)
		}

		if (event.closesPlayer) closePlayer()
	}

	private fun closePlayer() {
		if (closed) return
		closed = true
		close()
	}

	private fun showToast(@StringRes message: Int) = showToast(context.getString(message))
	private fun showToast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()
}
