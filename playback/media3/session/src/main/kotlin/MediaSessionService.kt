package org.jellyfin.playback.media3.session

import android.content.Context
import android.os.Looper
import androidx.media3.session.MediaSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.plus
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.plugin.PlayerService
import org.jellyfin.playback.core.queue.queue

class MediaSessionService(
	private val androidContext: Context,
	private val options: MediaSessionOptions,
) : PlayerService() {
	override suspend fun onInitialize() {
		val player = MediaSessionPlayer(
			looper = Looper.getMainLooper(),
			scope = coroutineScope,
			state = state,
			manager = manager,
		)
		val session = MediaSession.Builder(androidContext, player).apply {
			setId(options.notificationId.toString())
			setSessionActivity(options.openIntent)
		}.build()

		combine(manager.queue.entry, state.playState) { entry, playState -> serviceNeed(entry != null, playState) }
			.distinctUntilChanged()
			.onEach { need ->
				when (need) {
					ServiceNeed.START -> AndroidMediaService.start(androidContext, session, options)
					ServiceNeed.KEEP -> Unit
					ServiceNeed.STOP -> AndroidMediaService.stop(androidContext)
				}
			}
			.launchIn(coroutineScope + Dispatchers.Main)
	}
}

internal enum class ServiceNeed { START, KEEP, STOP }

/** Paused it stays as it is: the system takes it away after a while, playing on brings it back. */
internal fun serviceNeed(hasEntry: Boolean, playState: PlayState) = when {
	!hasEntry -> ServiceNeed.STOP
	playState == PlayState.PLAYING -> ServiceNeed.START
	else -> ServiceNeed.KEEP
}
