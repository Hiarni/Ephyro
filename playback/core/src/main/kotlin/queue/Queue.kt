package org.jellyfin.playback.core.queue

import kotlinx.coroutines.flow.StateFlow
import org.jellyfin.playback.core.queue.supplier.QueueSupplier

interface Queue {
	companion object {
		const val INDEX_NONE = -1
	}

	/**
	 * Get an estimated size of the queue. This may be off when the used suppliers are guessing their size.
	 */
	val estimatedSize: Int

	/**
	 * Counts the suppliers that were added: entries at the end of the queue change neither [entry] nor [entries] at first.
	 */
	val additions: StateFlow<Int>

	/**
	 * Index of the currently playing entry, or -1 if none.
	 */
	val entryIndex: StateFlow<Int>

	/**
	 * Currently playing entry or null.
	 */
	val entry: StateFlow<QueueEntry?>

	/**
	 * The currently loaded queue entries in their original order. This contains at least the currently playing entry and previous
	 * (unremoved) entries. Any upcoming entries are only added when they are at least peaked into using [peekNext] first.
	 */
	val entries: StateFlow<List<QueueEntry>>

	/**
	 * Add a supplier of queue items to the end of the queue. If there is no current entry, it automatically fetches and plays the
	 * entry at [startIndex] (an index into the whole queue), or the first entry when the index lies outside the queue.
	 */
	fun addSupplier(supplier: QueueSupplier, startIndex: Int = 0)

	/**
	 * Get all current suppliers of this queue.
	 */
	fun getSuppliers(): Collection<QueueSupplier>

	/**
	 * Clear all queue state, including suppliers, entries and currently playing entry.
	 */
	fun clear()

	/**
	 * Put the playing [entry] into a larger queue without interrupting it: [supplier] replaces the whole queue and [entry] takes the
	 * place of its item at [index], for example a live channel once the list of all channels is known. The play history is cleared.
	 * Returns false, and changes nothing, when [entry] is no longer the current entry or [index] lies outside the supplier.
	 */
	suspend fun surroundEntry(entry: QueueEntry, supplier: QueueSupplier, index: Int): Boolean

	/**
	 * Set the current entry to the previously played entry. Without play history (playback started in the middle of the queue) it
	 * goes to the entry before the current one. Does nothing if there is no previous entry.
	 */
	suspend fun previous(): QueueEntry?

	/**
	 * Play the next entry in the queue.
	 *
	 * @param usePlaybackOrder Whether to use the playback order from the [PlayerState]. Default to true.
	 * @param useRepeatMode Whether to use the repeat mode from the [PlayerState]. Default to false.
	 */
	suspend fun next(usePlaybackOrder: Boolean = true, useRepeatMode: Boolean = false): QueueEntry?

	/**
	 * Skip to the given index.
	 *
	 * @param index The index of the entry to play
	 * @param saveHistory Whether to save the current entry to the play history
	 */
	suspend fun setIndex(index: Int, saveHistory: Boolean = false): QueueEntry?

	/**
	 * Find the index of a given entry.
	 *
	 * @param entry The entry to find the index for
	 */
	fun indexOf(entry: QueueEntry): Int?


	/**
	 * Remove a given queue entry.
	 *
	 * @param entry The entry to remove
	 */
	suspend fun removeEntry(entry: QueueEntry)

	/**
	 * Get the entry [previous] would go to or null if none.
	 */
	suspend fun peekPrevious(): QueueEntry?

	/**
	 * Get the next entry or null if none.
	 *
	 * @param usePlaybackOrder Whether to use the playback order from the [PlayerState]. Default to true.
	 * @param useRepeatMode Whether to use the repeat mode from the [PlayerState]. Default to false.
	 */
	suspend fun peekNext(
		usePlaybackOrder: Boolean = true,
		useRepeatMode: Boolean = false,
	): QueueEntry?

	/**
	 * Get the next n entries in the queue. Where n is the amount to fetch. The returned collection may be smaller or empty depending on
	 * the entries in the queue.
	 *
	 * @param usePlaybackOrder Whether to use the playback order from the [PlayerState]. Default to true.
	 * @param useRepeatMode Whether to use the repeat mode from the [PlayerState]. Default to false.
	 */
	suspend fun peekNext(
		amount: Int,
		usePlaybackOrder: Boolean = true,
		useRepeatMode: Boolean = false,
	): Collection<QueueEntry>
}
