package org.jellyfin.playback.media3.session

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player.Commands
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.model.PlaybackOrder
import org.jellyfin.playback.core.model.RepeatMode
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.metadata
import org.jellyfin.playback.core.queue.queue
import timber.log.Timber

@OptIn(UnstableApi::class)
internal class MediaSessionPlayer(
	looper: Looper,
	private val scope: CoroutineScope,
	private val state: org.jellyfin.playback.core.PlayerState,
	private val manager: PlaybackManager,
) : SimpleBasePlayer(looper) {
	// Neighbours of the current entry. Looking them up may load items from the server, so they are
	// collected asynchronously: getState() is called on the main thread and must not block it. The
	// lookup itself runs on the main thread too, as the queue is not thread-safe and the UI changes it there.
	private class Neighbours(val current: QueueEntry?, val previous: QueueEntry?, val next: QueueEntry?)

	@Volatile
	private var neighbours = Neighbours(null, null, null)

	init {
		// Invalidate mediasession state when certain player state changes
		// One collector for both triggers: a newer change cancels a lookup that is still running
		scope.launch(Dispatchers.Main) {
			combine(manager.queue.entry, manager.queue.entries) { entry, _ -> entry }
				.collectLatest { updateNeighbours() }
		}
		state.playState.invalidateStateOnEach(scope)
		state.buffering.invalidateStateOnEach(scope)
		state.videoSize.invalidateStateOnEach(scope)
		state.speed.invalidateStateOnEach(scope)
		state.playbackOrder.invalidateStateOnEach(scope)
	}

	private suspend fun updateNeighbours() {
		val current = manager.queue.entry.value
		neighbours = if (current == null) Neighbours(null, null, null)
		else Neighbours(current, manager.queue.peekPrevious(), manager.queue.peekNext())
		invalidateState()
	}

	// Little helper function for the init block
	private fun <T> StateFlow<T>.invalidateStateOnEach(
		scope: CoroutineScope,
	) = onEach {
		withContext(Dispatchers.Main) { invalidateState() }
	}.launchIn(scope)

	override fun getState(): State = State.Builder().apply {
		setAvailableCommands(Commands.Builder().apply {
			add(COMMAND_PLAY_PAUSE)
			add(COMMAND_PREPARE)
			add(COMMAND_STOP)
			add(COMMAND_SEEK_TO_DEFAULT_POSITION)
			add(COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
			// Once the neighbours of the current entry are known they are exact, also in shuffle (where the
			// position in the list says nothing about what comes next); until then estimate from the position
			val knownNeighbours = neighbours.takeIf { it.current != null && it.current == manager.queue.entry.value }
			val allowPrevious = knownNeighbours?.let { it.previous != null } ?: (manager.queue.entryIndex.value > 0)
			addIf(COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, allowPrevious)
			addIf(COMMAND_SEEK_TO_PREVIOUS, allowPrevious)
			val allowNext = knownNeighbours?.let { it.next != null } ?: (manager.queue.entryIndex.value < (manager.queue.estimatedSize - 1))
			addIf(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, allowNext)
			addIf(COMMAND_SEEK_TO_NEXT, allowNext)
			// add(COMMAND_SEEK_TO_MEDIA_ITEM)
			add(COMMAND_SEEK_BACK)
			add(COMMAND_SEEK_FORWARD)
			add(COMMAND_SET_SPEED_AND_PITCH)
			add(COMMAND_SET_SHUFFLE_MODE)
			add(COMMAND_SET_REPEAT_MODE)
			add(COMMAND_GET_CURRENT_MEDIA_ITEM)
			add(COMMAND_GET_TIMELINE)
			add(COMMAND_GET_MEDIA_ITEMS_METADATA)
			// add(COMMAND_SET_MEDIA_ITEMS_METADATA)
			// add(COMMAND_SET_MEDIA_ITEM)
			// add(COMMAND_CHANGE_MEDIA_ITEMS)
			// add(COMMAND_GET_AUDIO_ATTRIBUTES)
			// add(COMMAND_GET_VOLUME)
			add(COMMAND_GET_DEVICE_VOLUME)
			// add(COMMAND_SET_VOLUME)
			add(COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS)
			add(COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS)
			// add(COMMAND_SET_VIDEO_SURFACE)
			// add(COMMAND_GET_TEXT)
			// add(COMMAND_SET_TRACK_SELECTION_PARAMETERS)
			// add(COMMAND_GET_TRACKS)
		}.build())

		run {
			val current = manager.queue.entry.value
			// Until the neighbours of a new entry are known, show it alone
			val known = neighbours.takeIf { it.current == current }

			if (current != null) {
				// The ids of the list must differ: of the same song in a row only the one that plays is shown
				val previous = known?.previous?.takeIf { it.metadata.mediaId != current.metadata.mediaId }
				val next = known?.next?.takeIf { it.metadata.mediaId != current.metadata.mediaId }

				val playlist = listOfNotNull(previous, current, next)
					.distinctBy { it.metadata.mediaId }
					.map {
						MediaItemData.Builder(requireNotNull(it.metadata.mediaId)).apply {
							setMediaItem(it.metadata.toMediaItem())
							setDurationUs(it.metadata.duration?.inWholeMicroseconds ?: C.TIME_UNSET)
						}.build()
					}
				setPlaylist(playlist)

				setPlaybackState(if (state.buffering.value) STATE_BUFFERING else when (state.playState.value) {
					PlayState.STOPPED -> STATE_IDLE
					PlayState.PLAYING -> STATE_READY
					PlayState.PAUSED -> STATE_READY
					PlayState.ERROR -> STATE_ENDED
				})

				setCurrentMediaItemIndex(if (previous == null) 0 else 1)
			} else {
				setPlaybackState(STATE_IDLE)
				setCurrentMediaItemIndex(C.INDEX_UNSET)
			}
		}

		setContentPositionMs { state.positionInfo.active.inWholeMilliseconds }
		setContentBufferedPositionMs { state.positionInfo.buffer.inWholeMilliseconds }

		// While it loads the player is paused without anybody having paused it
		setPlayWhenReady(state.playState.value == PlayState.PLAYING || state.buffering.value, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
		setPlaybackParameters(PlaybackParameters(state.speed.value))
		setShuffleModeEnabled(state.playbackOrder.value != PlaybackOrder.DEFAULT)
		setRepeatMode(if (state.repeatMode.value == RepeatMode.NONE) REPEAT_MODE_OFF else REPEAT_MODE_ALL)
		setVideoSize(state.videoSize.value.let { VideoSize(it.width, it.height, it.pixelRatio) })
		@Suppress("MagicNumber")
		setDeviceVolume((state.volume.volume * 100).toInt())
		setIsDeviceMuted(state.volume.muted)
		setSeekBackIncrementMs(manager.options.defaultRewindAmount().inWholeMilliseconds)
		setSeekForwardIncrementMs(manager.options.defaultFastForwardAmount().inWholeMilliseconds)
	}.build()

	override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
		Timber.d("handleSetPlayWhenReady(playWhenReady=${playWhenReady})")
		if (playWhenReady) state.unpause()
		else state.pause()
		return Futures.immediateVoidFuture()
	}

	override fun handlePrepare(): ListenableFuture<*> {
		Timber.d("handlePrepare()")
		return Futures.immediateVoidFuture()
	}

	override fun handleStop(): ListenableFuture<*> {
		Timber.d("handleStop()")
		state.stop()
		return Futures.immediateVoidFuture()
	}

	override fun handleSeek(
		mediaItemIndex: Int,
		positionMs: Long,
		seekCommand: Int,
	): ListenableFuture<*> = scope.future(Dispatchers.Main) {
		Timber.d("handleSeek(mediaItemIndex=$mediaItemIndex, positionMs=$positionMs, seekCommand=$seekCommand)")
		manager.queue.handleSessionSeek(mediaItemIndex, positionMs, seekCommand) { state.seek(it) }
	}

	override fun handleSetPlaybackParameters(playbackParameters: PlaybackParameters): ListenableFuture<*> {
		Timber.d("handleSetPlaybackParameters(playbackParameters=${playbackParameters})")
		state.setSpeed(playbackParameters.speed)
		return Futures.immediateVoidFuture()
	}

	override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
		Timber.d("handleSetShuffleModeEnabled(shuffleModeEnabled=${shuffleModeEnabled})")
		val playbackOrder = when (shuffleModeEnabled) {
			true -> PlaybackOrder.SHUFFLE
			false -> PlaybackOrder.DEFAULT
		}
		state.setPlaybackOrder(playbackOrder)
		return Futures.immediateVoidFuture()
	}

	override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
		Timber.d("handleSetRepeatMode(repeatMode=${repeatMode})")
		val mode = when (repeatMode) {
			REPEAT_MODE_ONE,
			REPEAT_MODE_ALL -> RepeatMode.REPEAT_ENTRY_INFINITE

			else -> RepeatMode.NONE
		}
		state.setRepeatMode(mode)
		return Futures.immediateVoidFuture()
	}

	override fun handleIncreaseDeviceVolume(flags: Int): ListenableFuture<*> {
		state.volume.increaseVolume()
		return Futures.immediateVoidFuture()
	}

	override fun handleDecreaseDeviceVolume(flags: Int): ListenableFuture<*> {
		state.volume.decreaseVolume()
		return Futures.immediateVoidFuture()
	}

	override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int): ListenableFuture<*> {
		@Suppress("MagicNumber")
		state.volume.setVolume(deviceVolume / 100f)
		return Futures.immediateVoidFuture()
	}

	override fun handleSetDeviceMuted(muted: Boolean, flags: Int): ListenableFuture<*> {
		if (muted) state.volume.mute()
		else state.volume.unmute()
		return Futures.immediateVoidFuture()
	}

	override fun handleRelease(): ListenableFuture<*> {
		return Futures.immediateVoidFuture()
	}
}
