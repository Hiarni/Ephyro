package org.jellyfin.playback.core.plugin

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.PlayerState
import kotlin.coroutines.CoroutineContext

abstract class PlayerService {
	private lateinit var _manager: PlaybackManager
	private lateinit var _state: PlayerState
	private lateinit var _coroutineScope: CoroutineScope

	/** [context] holds the job of the service, tests add a dispatcher so the service listens once this returns. */
	internal fun initialize(manager: PlaybackManager, state: PlayerState, context: CoroutineContext) {
		_manager = manager
		_state = state
		_coroutineScope = CoroutineScope(context)

		_coroutineScope.launch {
			onInitialize()
		}
	}

	val manager: PlaybackManager get() = _manager
	val state: PlayerState get() = _state
	val coroutineScope: CoroutineScope get() = _coroutineScope

	open suspend fun onInitialize() = Unit
}
