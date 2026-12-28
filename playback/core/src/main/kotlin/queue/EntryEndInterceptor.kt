package org.jellyfin.playback.core.queue

/**
 * What the queue does after an entry ended on its own.
 */
enum class EntryEndAction {
	/** Move on as set in the player: playback order and repeat mode apply. The default without an interceptor. */
	ADVANCE,

	/** Play the entry after this one in the order of the queue, whatever the playback order and repeat mode say. */
	NEXT_IN_QUEUE,

	/** Do nothing: the interceptor takes over (it stopped playback, for example). */
	HOLD,
}

/**
 * Decides what follows an entry that ended on its own, before the queue moves on. An installed player service that implements this
 * is used by the [QueueService] of the same player, the first one wins.
 *
 * Only the [QueueService] advances the queue: an implementation returns what it should do and never calls [Queue.next] itself.
 */
fun interface EntryEndInterceptor {
	/**
	 * Called on the main thread once per ended [entry], only while it is still the current entry of the queue. When the user
	 * moves on or stops while this suspends, the returned action is dropped.
	 */
	suspend fun onEntryEnd(entry: QueueEntry): EntryEndAction

	/**
	 * Whether playback is going to stop after [entry] as things are now, so the next entry is not preloaded. Asked shortly before
	 * the end, must not change anything.
	 */
	suspend fun stopsAfter(entry: QueueEntry): Boolean = false
}
