package org.jellyfin.androidtv.ui.playback

import android.content.Context
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.sdk.model.api.BaseItemDto
import kotlin.time.Duration

interface MediaManager {
	fun hasAudioQueueItems(): Boolean
	val currentAudioQueueSize: Int
	val currentAudioPosition: Long
	val currentAudioQueueDisplayPosition: String?
	val currentAudioQueueDisplaySize: String?
	val currentAudioItem: BaseItemDto?

	/** The entry of the queue with [currentAudioItem], and where it is in the queue. */
	val currentAudioEntry: QueueEntry?
	val currentAudioIndex: Int

	fun toggleRepeat(): Boolean
	val isRepeatMode: Boolean
	val isShuffleMode: Boolean
	fun addAudioEventListener(listener: AudioEventListener)
	fun removeAudioEventListener(listener: AudioEventListener)
	fun queueAudioItem(item: BaseItemDto)
	fun clearAudioQueue()
	fun addToAudioQueue(items: List<BaseItemDto>)
	fun removeFromAudioQueue(entry: QueueEntry)
	val isPlayingAudio: Boolean
	/** Plays [items] from the one at [position] on, that one from [start]: only audio books keep where the user was. */
	fun playNow(context: Context, items: List<BaseItemDto>, position: Int, shuffle: Boolean, start: Duration = Duration.ZERO)
	fun playFrom(entry: QueueEntry): Boolean
	fun shuffleAudioQueue()
	fun hasNextAudioItem(): Boolean
	fun hasPrevAudioItem(): Boolean
	fun nextAudioItem(): Int
	fun prevAudioItem(): Int
	fun togglePlayPause()
	fun fastForward()
	fun rewind()
}
