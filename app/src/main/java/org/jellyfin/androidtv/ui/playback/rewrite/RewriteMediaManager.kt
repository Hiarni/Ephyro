package org.jellyfin.androidtv.ui.playback.rewrite

import android.content.Context
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlin.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.integration.dream.visibleInScreensaver
import org.jellyfin.androidtv.ui.playback.AudioEventListener
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.playback.PlaybackState
import org.jellyfin.androidtv.ui.playback.atStartStream
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.model.PlaybackOrder
import org.jellyfin.playback.core.model.RepeatMode
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.core.queue.supplier.QueueSupplier
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.createBaseItemQueueEntry
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaType
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@Suppress("TooManyFunctions")
class RewriteMediaManager(
	private val api: ApiClient,
	private val playbackManager: PlaybackManager,
) : MediaManager {
	override fun hasAudioQueueItems(): Boolean = playbackManager.queue.estimatedSize > 0 && currentAudioItem != null

	override val currentAudioQueueSize: Int
		get() = playbackManager.queue.estimatedSize

	override val currentAudioPosition: Long
		get() = playbackManager.state.positionInfo.active.inWholeMilliseconds

	override val currentAudioQueueDisplayPosition: String
		get() = (playbackManager.queue.entryIndex.value + 1).toString()

	override val currentAudioQueueDisplaySize: String
		get() = playbackManager.queue.estimatedSize.toString()

	override val currentAudioItem: BaseItemDto?
		get() = playbackManager.queue.entry.value?.baseItem
			?.takeIf { it.mediaType == MediaType.AUDIO }

	override val currentAudioEntry: QueueEntry?
		get() = playbackManager.queue.entry.value?.takeIf { it.baseItem?.mediaType == MediaType.AUDIO }

	override val currentAudioIndex: Int
		get() = playbackManager.queue.entryIndex.value

	override fun toggleRepeat(): Boolean {
		val newMode = when (playbackManager.state.repeatMode.value) {
			RepeatMode.NONE -> RepeatMode.REPEAT_ENTRY_INFINITE
			else -> RepeatMode.NONE
		}
		playbackManager.state.setRepeatMode(newMode)

		return isRepeatMode
	}

	override val isRepeatMode get() = playbackManager.state.repeatMode.value != RepeatMode.NONE

	override val isShuffleMode: Boolean
		get() = playbackManager.state.playbackOrder.value != PlaybackOrder.DEFAULT

	private val audioListeners = mutableListOf<AudioEventListener>()
	private var audioListenersJob: Job? = null

	override fun addAudioEventListener(listener: AudioEventListener) {
		audioListeners.add(listener)

		if (audioListenersJob == null) {
			audioListenersJob = ProcessLifecycleOwner.get().lifecycleScope.launch {
				watchPlaybackStateChanges()
			}
		}
	}

	private suspend fun watchPlaybackStateChanges() = coroutineScope {
		playbackManager.state.playState.onEach { playState ->
			notifyListeners {
				onPlaybackStateChange(
					when (playState) {
						PlayState.STOPPED -> PlaybackState.IDLE
						PlayState.PLAYING -> PlaybackState.PLAYING
						PlayState.PAUSED -> PlaybackState.PAUSED
						PlayState.ERROR -> PlaybackState.ERROR
					}, currentAudioItem
				)
			}
		}.launchIn(this)

		launch {
			// The position only moves while playing. Polling it otherwise woke the main thread ten times a
			// second for the whole app run, during video too, and created the audio player at start.
			playbackManager.state.playState.collectLatest { playState ->
				// Stopped: nothing to show, and reading the position would create the player
				if (playState == PlayState.STOPPED || playState == PlayState.ERROR) return@collectLatest
				while (true) {
					notifyListeners {
						onProgress(playbackManager.state.positionInfo.active.inWholeMilliseconds, playbackManager.state.positionInfo.duration.inWholeMilliseconds)
					}
					// Paused: the position only changes by seeking, so a slow refresh is enough
					delay(if (playState == PlayState.PLAYING) 100.milliseconds else 1.seconds)
				}
			}
		}

		playbackManager.queue.entry.onEach { entry ->
			val baseItem = entry?.baseItem
			notifyListeners {
				onQueueStatusChanged(baseItem?.mediaType == MediaType.AUDIO)
			}
		}.launchIn(this)
	}

	private fun notifyListeners(body: AudioEventListener.() -> Unit) {
		for (audioListener in audioListeners) {
			audioListener.body()
		}
	}

	override fun removeAudioEventListener(listener: AudioEventListener) {
		audioListeners.remove(listener)

		if (audioListeners.isEmpty()) {
			audioListenersJob?.cancel()
			audioListenersJob = null
		}
	}

	override fun queueAudioItem(item: BaseItemDto) {
		addToAudioQueue(listOf(item))
	}

	override fun clearAudioQueue() {
		playbackManager.state.stop()
	}

	override fun addToAudioQueue(items: List<BaseItemDto>) {
		if (items.isEmpty()) return

		playbackManager.queue.addSupplier(BaseItemQueueSupplier(api, items, true))
		playbackManager.state.setPlaybackOrder(if (isShuffleMode) PlaybackOrder.SHUFFLE else PlaybackOrder.DEFAULT)

		if (playbackManager.state.playState.value != PlayState.PLAYING) playbackManager.state.play()
	}

	// Queue changes may have to load items from the server: run them without blocking the main thread.
	// The callers only trigger them, the UI follows the queue's state flows.
	private val queueScope get() = ProcessLifecycleOwner.get().lifecycleScope

	override fun removeFromAudioQueue(entry: QueueEntry) {
		queueScope.launch { playbackManager.queue.removeEntry(entry) }
	}

	override val isPlayingAudio: Boolean
		get() = playbackManager.state.playState.value == PlayState.PLAYING

	private var startJob: Job? = null

	override fun playNow(context: Context, items: List<BaseItemDto>, position: Int, shuffle: Boolean, start: Duration) {
		val filteredItems = items.drop(position)
		startJob?.cancel()

		playbackManager.state.setPlaybackOrder(if (shuffle) PlaybackOrder.SHUFFLE else PlaybackOrder.DEFAULT)
		playbackManager.queue.clear()

		if (filteredItems.isNotEmpty()) {
			val supplier = BaseItemQueueSupplier(api, filteredItems, true)
			// Main, not immediate: the seek runs after the player switched to the entry, like in the video player
			if (start > Duration.ZERO) startJob = queueScope.launch(Dispatchers.Main) {
				atStartStream(
					currentEntry = playbackManager.queue.entry,
					isStartEntry = { playbackManager.queue.entryIndex.value == 0 && playbackManager.queue.getSuppliers().any { it === supplier } },
				) { playbackManager.state.seek(start) }
			}
			playbackManager.queue.addSupplier(supplier)
			playbackManager.state.play()
		}
	}

	override fun playFrom(entry: QueueEntry): Boolean {
		val index = playbackManager.queue.indexOf(entry) ?: return false
		queueScope.launch { playbackManager.queue.setIndex(index, saveHistory = true) }
		return true
	}

	override fun shuffleAudioQueue() {
		val newMode = when (playbackManager.state.playbackOrder.value) {
			PlaybackOrder.DEFAULT -> PlaybackOrder.SHUFFLE
			else -> PlaybackOrder.DEFAULT
		}

		playbackManager.state.setPlaybackOrder(newMode)
	}

	// Estimate without a lookup that could block the main thread. In shuffle the queue position says
	// nothing about what is left, so any other entry counts.
	override fun hasNextAudioItem(): Boolean = when (playbackManager.state.playbackOrder.value) {
		PlaybackOrder.DEFAULT -> playbackManager.queue.entryIndex.value < playbackManager.queue.estimatedSize - 1
		else -> playbackManager.queue.estimatedSize > 1
	}

	override fun hasPrevAudioItem(): Boolean = playbackManager.queue.entryIndex.value > 0

	override fun nextAudioItem(): Int {
		queueScope.launch {
			playbackManager.queue.next()
			notifyListeners { onQueueStatusChanged(hasAudioQueueItems()) }
		}

		return playbackManager.queue.entryIndex.value
	}

	override fun prevAudioItem(): Int {
		queueScope.launch {
			playbackManager.queue.previous()
			notifyListeners { onQueueStatusChanged(hasAudioQueueItems()) }
		}

		return playbackManager.queue.entryIndex.value
	}

	override fun rewind() {
		playbackManager.state.rewind()
	}

	override fun togglePlayPause() {
		// While it loads the player is paused without anybody having paused it
		val playing = playbackManager.state.playState.value == PlayState.PLAYING || playbackManager.state.buffering.value
		if (playing) playbackManager.state.pause() else playbackManager.state.unpause()
	}

	override fun fastForward() {
		playbackManager.state.fastForward()
	}

	/**
	 * A simple [QueueSupplier] implementation for compatibility with existing UI/playback code. It contains
	 * a mutable BaseItemDto list that is used to retrieve items from.
	 */
	class BaseItemQueueSupplier(
		private val api: ApiClient,
		val items: List<BaseItemDto>,
		val visibleInScreensaver: Boolean,
	) : QueueSupplier {
		override val size: Int
			get() = items.size

		override suspend fun getItem(index: Int): QueueEntry? {
			val item = items.getOrNull(index) ?: return null
			return createBaseItemQueueEntry(api, item).also {
				it.visibleInScreensaver = visibleInScreensaver
			}
		}
	}
}
