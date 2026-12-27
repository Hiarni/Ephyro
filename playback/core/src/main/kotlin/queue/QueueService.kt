package org.jellyfin.playback.core.queue

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.model.PlaybackOrder
import org.jellyfin.playback.core.model.RepeatMode
import org.jellyfin.playback.core.plugin.PlayerService
import org.jellyfin.playback.core.queue.order.DefaultOrderIndexProvider
import org.jellyfin.playback.core.queue.order.OrderIndexProvider
import org.jellyfin.playback.core.queue.order.RandomOrderIndexProvider
import org.jellyfin.playback.core.queue.order.ShuffleOrderIndexProvider
import org.jellyfin.playback.core.queue.supplier.QueueSupplier
import kotlin.math.max
import kotlin.time.Duration

class QueueService internal constructor(
	// The main thread in the app, replaceable so the queue logic can run in JVM tests
	private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
	// Asked before moving on when an entry ended on its own
	private val entryEndInterceptor: EntryEndInterceptor? = null,
) : PlayerService(), Queue {
	private val suppliers = mutableListOf<QueueSupplier>()
	private var currentSupplierIndex = 0
	private var currentSupplierEntryIndex = 0
	private val fetchedEntries: MutableList<QueueEntry> = mutableListOf()
	private var removedEntries = 0

	/** The queue played to its end: there is no entry although it has some. */
	private var ended = false

	private var defaultOrderIndexProvider = DefaultOrderIndexProvider()
	private var orderIndexProvider: OrderIndexProvider = defaultOrderIndexProvider
	private var currentQueueIndicesPlayed = mutableListOf<Int>()

	override val estimatedSize get() = max(fetchedEntries.size, suppliers.sumOf { it.size } - removedEntries)

	private val _additions = MutableStateFlow(0)
	override val additions: StateFlow<Int> get() = _additions.asStateFlow()

	private val _entryIndex = MutableStateFlow(Queue.INDEX_NONE)
	override val entryIndex: StateFlow<Int> get() = _entryIndex.asStateFlow()

	private val _entry = MutableStateFlow<QueueEntry?>(null)
	override val entry: StateFlow<QueueEntry?> get() = _entry.asStateFlow()

	private val _entries = MutableStateFlow<List<QueueEntry>>(emptyList())
	override val entries: StateFlow<List<QueueEntry>> get() = _entries.asStateFlow()

	// The queue is not thread-safe: everything that changes it runs on the main thread, like the UI
	override suspend fun onInitialize() {
		// Reset calculated next-up indices when playback order changes
		state.playbackOrder
			.onEach { playbackOrder ->
				orderIndexProvider = when (playbackOrder) {
					PlaybackOrder.DEFAULT -> defaultOrderIndexProvider
					PlaybackOrder.RANDOM -> RandomOrderIndexProvider()
					PlaybackOrder.SHUFFLE -> ShuffleOrderIndexProvider()
				}
			}
			.launchIn(coroutineScope + mainDispatcher)

		// Automatically advance or repeat when the current stream ends
		state.backendEvents
			.filterIsInstance<PlayerBackendEvent.MediaStreamEnded>()
			.onEach { event -> onEntryEnd(event.stream.queueEntry) }
			.launchIn(coroutineScope + mainDispatcher)
	}

	/**
	 * The only place that moves on by itself. An end that arrives after the queue left [endedEntry] is dropped: the user pressed
	 * next at the same moment, or the backend played the old entry to its end while the new one was loading. Moving on again would
	 * skip an entry. The same goes for a stop, the queue has no entry then.
	 */
	private suspend fun onEntryEnd(endedEntry: QueueEntry) {
		if (_entry.value !== endedEntry) return

		val action = entryEndInterceptor?.onEntryEnd(endedEntry) ?: EntryEndAction.ADVANCE
		// The interceptor may have suspended
		if (action == EntryEndAction.HOLD || _entry.value !== endedEntry) return

		val useQueueOrder = action == EntryEndAction.NEXT_IN_QUEUE
		val repeat = !useQueueOrder && state.repeatMode.value != RepeatMode.NONE
		val nextEntry = next(usePlaybackOrder = !useQueueOrder, useRepeatMode = !useQueueOrder)

		if (nextEntry === endedEntry && repeat) withContext(mainDispatcher) {
			state.seek(Duration.ZERO)
			state.play()
		} else if (nextEntry == null && _entryIndex.value != Queue.INDEX_NONE) {
			setIndex(Queue.INDEX_NONE, true)
		}
	}

	// Entry management

	override fun addSupplier(supplier: QueueSupplier, startIndex: Int) {
		suppliers.add(supplier)
		_additions.value++

		if (_entryIndex.value == Queue.INDEX_NONE) {
			// The queue came to its end before: go on with what is new, not with the first entry once more
			val first = if (ended) (estimatedSize - supplier.size).coerceAtLeast(0) else 0
			// The chosen entry (e.g. the episode picked in a season list), the first one if the index lies outside the queue
			val index = (first + startIndex).takeIf { it in first until estimatedSize } ?: first
			coroutineScope.launch(mainDispatcher) {
				if (setIndex(index) == null && index != 0) setIndex(0)
			}
		}
	}

	override fun getSuppliers(): Collection<QueueSupplier> {
		return suppliers.toList()
	}

	private suspend fun getOrSupplyEntry(index: Int): QueueEntry? {
		// Fetch additional entries from suppliers until we reach the desired index
		var entriesChanged = false
		while (index >= fetchedEntries.size) {
			// No more suppliers to try
			if (currentSupplierIndex >= suppliers.size) break

			val supplier = suppliers[currentSupplierIndex]
			val nextEntry = supplier.getItem(currentSupplierEntryIndex)

			if (nextEntry != null) {
				// Add entry to cache and increase entry index
				fetchedEntries.add(nextEntry)
				entriesChanged = true
				currentSupplierEntryIndex++
			} else {
				// Move to the next supplier if current one is exhausted
				currentSupplierIndex++
				currentSupplierEntryIndex = 0
			}
		}
		if (entriesChanged) _entries.value = fetchedEntries.toList()

		// Return entry or null if not found
		return if (index >= 0 && index < fetchedEntries.size) fetchedEntries[index]
		else null
	}

	override fun indexOf(entry: QueueEntry): Int? {
		return fetchedEntries.indexOf(entry).takeIf { index -> index != -1 }
	}

	override suspend fun removeEntry(entry: QueueEntry) {
		val index = indexOf(entry) ?: return

		// Add to removed list
		removedEntries++

		// Remove from fetched list
		fetchedEntries.removeAt(index)

		// Update indices
		currentQueueIndicesPlayed.removeAll { it == index }
		currentQueueIndicesPlayed.replaceAll { if (it > index) it - 1 else it }
		if (_entryIndex.value >= index) _entryIndex.value -= 1

		orderIndexProvider.notifyRemoved(index)

		// Play next entry if the removed entry is currently the active one
		if (_entry.value == entry) playAfterRemoved()

		// Update emitted entries
		_entries.value = fetchedEntries.toList()
	}

	/**
	 * The entry that played is gone, the index stands on the one before. That one only tells the default order where to go on: it
	 * did not play now, so it is not part of the history and still open in the other orders. Without a next entry playback ends.
	 */
	private suspend fun playAfterRemoved() {
		val current = if (orderIndexProvider === defaultOrderIndexProvider) _entryIndex.value else Queue.INDEX_NONE
		val index = if (estimatedSize == 0) null
		else orderIndexProvider.provideIndices(1, estimatedSize, currentQueueIndicesPlayed, current).firstOrNull()

		if (index != null) orderIndexProvider.useNextIndex()
		setIndex(index ?: Queue.INDEX_NONE)
	}

	override fun clear() {
		ended = false
		suppliers.clear()
		currentSupplierIndex = 0
		currentSupplierEntryIndex = 0
		fetchedEntries.clear()
		// Left over, the estimated size of the next queue came out too small and cut off its start index
		removedEntries = 0
		_entries.value = emptyList()
		_entry.value = null
		_entryIndex.value = Queue.INDEX_NONE
		currentQueueIndicesPlayed.clear()
	}

	override suspend fun surroundEntry(entry: QueueEntry, supplier: QueueSupplier, index: Int): Boolean {
		if (index !in 0 until supplier.size) return false

		// Everything that may suspend comes first, the queue changes in one step afterwards
		val previousEntries = (0 until index).map { supplier.getItem(it) ?: return false }
		if (_entry.value !== entry) return false

		suppliers.clear()
		suppliers.add(supplier)
		currentSupplierIndex = 0
		currentSupplierEntryIndex = index + 1
		fetchedEntries.clear()
		fetchedEntries.addAll(previousEntries)
		fetchedEntries.add(entry)
		removedEntries = 0
		currentQueueIndicesPlayed.clear()
		_entries.value = fetchedEntries.toList()
		// The entry itself stays the same, so nothing plays again
		_entryIndex.value = index
		return true
	}

	// Preloading

	private fun getNextIndices(amount: Int, usePlaybackOrder: Boolean, useRepeatMode: Boolean): Collection<Int> {
		val provider = if (usePlaybackOrder) orderIndexProvider else defaultOrderIndexProvider
		val repeatMode = if (useRepeatMode) state.repeatMode.value else RepeatMode.NONE

		return when (repeatMode) {
			RepeatMode.NONE -> provider.provideIndices(amount, estimatedSize, currentQueueIndicesPlayed, _entryIndex.value)

			RepeatMode.REPEAT_ENTRY_ONCE -> buildList(amount) {
				add(_entryIndex.value)
				addAll(provider.provideIndices(amount - 1, estimatedSize, currentQueueIndicesPlayed, _entryIndex.value))
			}.take(amount)

			RepeatMode.REPEAT_ENTRY_INFINITE -> List(amount) { _entryIndex.value }
		}
	}

	// Jumping

	// Without history (playback started in the middle of the queue) the entry before the current one, like the old player
	private fun previousIndexWithoutHistory(): Int? = (_entryIndex.value - 1).takeIf { _entryIndex.value > 0 }

	override suspend fun previous(): QueueEntry? {
		val index = currentQueueIndicesPlayed.removeLastOrNull() ?: previousIndexWithoutHistory() ?: return null
		return setIndex(index)
	}

	override suspend fun next(usePlaybackOrder: Boolean, useRepeatMode: Boolean): QueueEntry? {
		val index = getNextIndices(1, usePlaybackOrder, useRepeatMode).firstOrNull() ?: return null

		val provider = if (usePlaybackOrder) orderIndexProvider else defaultOrderIndexProvider
		val repeatMode = if (useRepeatMode) state.repeatMode.value else RepeatMode.NONE

		// Automatically set repeat mode back to none when using the ONCE option
		if (repeatMode == RepeatMode.REPEAT_ENTRY_ONCE && index == this._entryIndex.value) {
			state.setRepeatMode(RepeatMode.NONE)
		} else if (repeatMode == RepeatMode.NONE) {
			provider.useNextIndex()
		}

		return setIndex(index, true)
	}

	override suspend fun setIndex(index: Int, saveHistory: Boolean): QueueEntry? {
		if (index < 0 && index != Queue.INDEX_NONE) return null

		// Save previous index. Not when it plays again: previous would have to go through every repeat
		if (saveHistory && _entryIndex.value != Queue.INDEX_NONE && _entryIndex.value != index) {
			currentQueueIndicesPlayed.add(_entryIndex.value)
		}

		// Set new index
		val currentEntry = getOrSupplyEntry(index)
		ended = currentEntry == null
		_entryIndex.value = if (currentEntry == null) Queue.INDEX_NONE else index
		_entry.value = currentEntry

		return currentEntry
	}

	// Peeking

	override suspend fun peekPrevious(): QueueEntry? {
		val index = currentQueueIndicesPlayed.lastOrNull() ?: previousIndexWithoutHistory() ?: return null
		return getOrSupplyEntry(index)
	}

	override suspend fun peekNext(
		usePlaybackOrder: Boolean,
		useRepeatMode: Boolean,
	): QueueEntry? = peekNext(1, usePlaybackOrder, useRepeatMode).firstOrNull()

	override suspend fun peekNext(
		amount: Int,
		usePlaybackOrder: Boolean,
		useRepeatMode: Boolean,
	): Collection<QueueEntry> {
		return getNextIndices(amount, usePlaybackOrder, useRepeatMode)
			.mapNotNull { index -> getOrSupplyEntry(index) }
	}
}

val PlaybackManager.queue: Queue get() = requireNotNull(getService<QueueService>())
