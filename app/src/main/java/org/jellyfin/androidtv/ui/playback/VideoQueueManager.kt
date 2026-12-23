package org.jellyfin.androidtv.ui.playback

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.mediastream.mediaStream
import org.jellyfin.playback.core.mediastream.mediaStreamFlow
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.track.TrackLanguageMemory
import org.jellyfin.sdk.model.api.BaseItemDto

class VideoQueueManager {
	private var _currentVideoQueue: List<BaseItemDto> = emptyList()
	private var _currentMediaPosition = -1
	@Volatile
	private var _lastPlayedAudioLanguageIsoCode: String? = null
	@Volatile
	private var _lastPlayedSubtitleLanguageIsoCode: String? = null

	fun setCurrentVideoQueue(items: List<BaseItemDto>?) {
		if (items.isNullOrEmpty()) return clearVideoQueue()

		_currentVideoQueue = items.toMutableList()
		_currentMediaPosition = 0
	}

	fun getCurrentVideoQueue(): List<BaseItemDto> = _currentVideoQueue

	fun setCurrentMediaPosition(currentMediaPosition: Int) {
		if (currentMediaPosition !in 0.._currentVideoQueue.size) return

		_currentMediaPosition = currentMediaPosition
	}

	fun getCurrentMediaPosition() = _currentMediaPosition

	/** The languages chosen last for the new player, shared with the legacy one: both use the same queue. */
	val trackLanguages = object : TrackLanguageMemory {
		override var audioLanguage: String? by ::_lastPlayedAudioLanguageIsoCode
		override var subtitleLanguage: String? by ::_lastPlayedSubtitleLanguageIsoCode
	}

	fun clearVideoQueue() {
		_currentVideoQueue = emptyList()
		_currentMediaPosition = -1
		_lastPlayedAudioLanguageIsoCode = null
		_lastPlayedSubtitleLanguageIsoCode = null
	}
}

/**
 * Where the new player starts in the legacy video queue: the [items] to hand to the queue and the index of the chosen item.
 */
data class VideoQueueStart(
	val items: List<BaseItemDto>,
	val startIndex: Int,
)

/**
 * Bridge from the legacy video queue to the new player's queue. A position outside the items (none set, or one past the end)
 * starts at the first item.
 */
fun videoQueueStart(items: List<BaseItemDto>, position: Int): VideoQueueStart =
	VideoQueueStart(items, position.takeIf { it in items.indices } ?: 0)

fun VideoQueueManager.toVideoQueueStart(): VideoQueueStart = videoQueueStart(getCurrentVideoQueue(), getCurrentMediaPosition())

/**
 * Write the new player's current entry back as the legacy queue position, which next up, still watching and the external player
 * read (the old player did the same on every item change). Only while the legacy queue is still the one the player was started
 * with ([items], same instance), so a queue launched later is left alone. Returns whether the position was written.
 */
fun VideoQueueManager.syncCurrentMediaPosition(items: List<BaseItemDto>, entryIndex: Int): Boolean {
	if (getCurrentVideoQueue() !== items || entryIndex !in items.indices) return false

	setCurrentMediaPosition(entryIndex)
	return true
}

/**
 * Wait until the queue's current entry ([currentEntry]) is the one matched by [isStartEntry] and has its media stream. Until then,
 * seeking (e.g. to the resume position) would act on the item that played before, or on nothing at all. Waiting for a play state
 * of the start entry is not enough: with the previous playlist still in the backend, the first states after preparing carry the
 * previous item, and the first one of the start entry is PLAYING, after the first frame was shown from the start.
 *
 * MediaStreamService hands the entry to the backend in the same main thread step that sets the stream, so a caller resumed by a
 * posting dispatcher (plain Main, not immediate) runs after the backend switched to the entry, before its first frame.
 */
suspend fun awaitStartStream(currentEntry: Flow<QueueEntry?>, isStartEntry: (QueueEntry) -> Boolean): PlayableMediaStream {
	val entry = currentEntry.filterNotNull().first { entry -> isStartEntry(entry) }
	return entry.mediaStream ?: entry.mediaStreamFlow.filterNotNull().first()
}

/**
 * Runs [action] once the start entry has its stream ([awaitStartStream]), unless the user went on to another entry meanwhile: the
 * start position belongs to the start entry only.
 */
suspend fun atStartStream(currentEntry: StateFlow<QueueEntry?>, isStartEntry: (QueueEntry) -> Boolean, action: () -> Unit) {
	val stream = awaitStartStream(currentEntry, isStartEntry)
	if (currentEntry.value === stream.queueEntry) action()
}
