package org.jellyfin.androidtv.ui.composable

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.model.PositionInfo
import org.jellyfin.playback.core.queue.queue
import org.koin.compose.koinInject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@Composable
fun rememberQueueEntry(
	playbackManager: PlaybackManager = koinInject(),
) = remember(playbackManager) {
	playbackManager.queue.entry
}.collectAsState()

/** The bar and the ring move less than a pixel in this time. */
private val PROGRESS_PRECISION = 250.milliseconds

/**
 * The position, read every [precision] while the screen is on, also when paused: it may be moved from here or a phone. Never while
 * playback is stopped: asking for it creates the player, which nobody needs then.
 */
@Composable
fun rememberPlayerPositionInfo(
	playbackManager: PlaybackManager = koinInject(),
	precision: Duration = 1.seconds
): State<PositionInfo> {
	val lifecycle = LocalLifecycleOwner.current.lifecycle
	val playState by playbackManager.state.playState.collectAsState()

	return produceState(PositionInfo.EMPTY, playbackManager, playState, lifecycle, precision) {
		if (playState == PlayState.STOPPED || playState == PlayState.ERROR) {
			value = PositionInfo.EMPTY
			return@produceState
		}

		val precisionMs = precision.inWholeMilliseconds
		lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
			while (true) {
				value = playbackManager.state.positionInfo
				delay(precisionMs - (value.active.inWholeMilliseconds % precisionMs))
			}
		}
	}
}

/** The position from 0 to 1, 0 while the duration is not known. */
fun PositionInfo.progress(): Float = if (duration <= Duration.ZERO) 0f else (active / duration).toFloat().coerceIn(0f, 1f)

@Composable
fun rememberPlayerProgress(
	playbackManager: PlaybackManager = koinInject(),
): State<Float> {
	val position = rememberPlayerPositionInfo(playbackManager, PROGRESS_PRECISION)
	return remember(position) { derivedStateOf { position.value.progress() } }
}
