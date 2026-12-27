package org.jellyfin.playback.media3.session

import android.content.Context
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import timber.log.Timber

/**
 * Keeps the app running while its music plays behind another app, and shows the notification. Without it the system freezes or
 * ends the app like any other nobody looks at.
 */
class AndroidMediaService : MediaSessionService() {
	@OptIn(UnstableApi::class)
	override fun onCreate() {
		super.onCreate()
		// The system may start it for others, or once more after the app ended: then nothing plays
		val (session, options) = playing ?: return stopSelf()
		setMediaNotificationProvider(
			DefaultMediaNotificationProvider.Builder(this)
				.setNotificationId(options.notificationId)
				.setChannelId(options.channelId)
				.build()
				.apply { setSmallIcon(options.iconSmall) }
		)
		addSession(session)
	}

	override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
		super.onStartCommand(intent, flags, startId)
		return START_NOT_STICKY
	}

	override fun onGetSession(
		controllerInfo: MediaSession.ControllerInfo,
	): MediaSession? = sessions.firstOrNull()

	/** The session outlives the service, it belongs to the player. */
	override fun onDestroy() {
		sessions.forEach(::removeSession)
		super.onDestroy()
	}

	companion object {
		private var playing: Pair<MediaSession, MediaSessionOptions>? = null

		fun start(context: Context, session: MediaSession, options: MediaSessionOptions) {
			playing = session to options
			try {
				context.startService(Intent(context, AndroidMediaService::class.java))
			} catch (err: IllegalStateException) {
				// Started by a remote control while another app is in front: it plays as long as the system lets it
				Timber.w(err, "The system does not allow the media service right now")
			}
		}

		fun stop(context: Context) {
			playing = null
			context.stopService(Intent(context, AndroidMediaService::class.java))
		}
	}
}
