package org.jellyfin.androidtv.ui.tv.music

import org.jellyfin.androidtv.ui.itemhandling.AudioQueueBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.playback.core.queue.QueueEntry
import java.util.WeakHashMap

/** Card keys for the tracks of the queue: they tell a track that is in it twice apart, also when it moves up. Main thread only. */
class QueueTrackKeys {
	private val numbers = WeakHashMap<QueueEntry, Int>()
	private var next = 0

	fun of(track: BaseRowItem): String {
		if (track !is AudioQueueBaseRowItem) return track.itemId.toString()
		return "${track.itemId}:${numbers.getOrPut(track.queueEntry) { next++ }}"
	}
}
