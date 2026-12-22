package org.jellyfin.androidtv.ui.playback

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.sdk.model.api.BaseItemDto

class VideoQueueManager {
	private var _currentVideoQueue: List<BaseItemDto> = emptyList()
	private var _currentMediaPosition = -1
	private var _lastPlayedAudioLanguageIsoCode: String? = null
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

	fun getLastPlayedAudioLanguageIsoCode(): String? {
		return _lastPlayedAudioLanguageIsoCode
	}

	fun setLastPlayedAudioLanguageIsoCode(isoCode: String) {
		_lastPlayedAudioLanguageIsoCode = isoCode
	}

	fun getLastPlayedSubtitleLanguageIsoCode(): String? {
		return _lastPlayedSubtitleLanguageIsoCode
	}

	fun setLastPlayedSubtitleLanguageIsoCode(isoCode: String?) {
		_lastPlayedSubtitleLanguageIsoCode = isoCode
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
 * Wait until the backend reports a play state for a stream of the entry matched by [isStartEntry]. Until then, seeking (e.g. to the
 * resume position) would act on the item that played before, or on nothing at all.
 */
suspend fun Flow<PlayerBackendEvent>.awaitStartEntry(isStartEntry: (QueueEntry) -> Boolean): QueueEntry =
	filterIsInstance<PlayerBackendEvent.PlayStateChanged>()
		.mapNotNull { event -> event.stream?.queueEntry }
		.first { entry -> isStartEntry(entry) }
