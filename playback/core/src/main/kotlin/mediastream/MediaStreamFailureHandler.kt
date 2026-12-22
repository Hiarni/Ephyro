package org.jellyfin.playback.core.mediastream

import org.jellyfin.playback.core.plugin.PlayerService
import org.jellyfin.playback.core.queue.QueueEntry

/**
 * Optional service that decides what happens when no stream can be resolved for the entry to play (first start or a refresh).
 * Without one, or for entries it does not handle, [MediaStreamService] skips to the next entry or stops.
 */
abstract class MediaStreamFailureHandler : PlayerService() {
	/** Whether this handler takes over failures of [entry]. The backend is stopped first, and the queue stays where it is. */
	abstract fun handlesFailure(entry: QueueEntry): Boolean

	/**
	 * No stream for [entry], the current one. [error] is what the resolver threw, null when it only found no playable stream.
	 * Called on the main thread.
	 */
	abstract suspend fun onStreamFailure(entry: QueueEntry, error: Throwable?)
}
