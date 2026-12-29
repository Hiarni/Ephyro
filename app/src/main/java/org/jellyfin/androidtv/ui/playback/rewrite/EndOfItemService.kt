package org.jellyfin.androidtv.ui.playback.rewrite

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import org.jellyfin.androidtv.preference.constant.NextUpBehavior
import org.jellyfin.androidtv.ui.playback.SleepTimer
import org.jellyfin.playback.core.PlayerState
import org.jellyfin.playback.core.mediastream.isLiveChannel
import org.jellyfin.playback.core.plugin.PlayerService
import org.jellyfin.playback.core.queue.EntryEndAction
import org.jellyfin.playback.core.queue.EntryEndInterceptor
import org.jellyfin.playback.core.queue.Queue
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.extensions.ticks
import timber.log.Timber
import java.util.UUID
import kotlin.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * What follows a video that ended on its own.
 */
enum class EndOfItemAction {
	/** Playback is over, the player closes. */
	STOP,

	/** Playback stops and the "next up" screen asks for the next item. */
	NEXT_UP,

	/** Playback stops and the "still watching" screen asks for the next item. */
	STILL_WATCHING,

	/** The next item plays right away. */
	ADVANCE,
}

/**
 * The rules of the legacy player (PlaybackController.itemComplete), in its order: the sleep timer set to the end of this item stops, as
 * does nothing to play next, a trailer (cinema mode intros are queued as trailers) always moves on silently, "still watching" goes
 * before "next up".
 *
 * [nextIsPart]: the title goes on in another file, so it has not ended yet and nothing is asked.
 *
 * [sleepTimerEndsHere] consumes the timer, so it is asked at every end: after the last item it would stay on. [stillWatchingDue] is
 * false when the feature is off, or on but not due yet: then "next up" decides, else no screen would follow.
 */
fun endOfItemAction(
	type: BaseItemKind?,
	hasNext: Boolean,
	sleepTimerEndsHere: () -> Boolean,
	stillWatchingDue: Boolean,
	nextUpBehavior: NextUpBehavior,
	nextIsPart: Boolean = false,
): EndOfItemAction = when {
	nextIsPart -> EndOfItemAction.ADVANCE
	sleepTimerEndsHere() -> EndOfItemAction.STOP
	!hasNext -> EndOfItemAction.STOP
	type == BaseItemKind.TRAILER -> EndOfItemAction.ADVANCE
	stillWatchingDue -> EndOfItemAction.STILL_WATCHING
	nextUpBehavior != NextUpBehavior.DISABLED -> EndOfItemAction.NEXT_UP
	else -> EndOfItemAction.ADVANCE
}

/**
 * Playback stopped after an item ended, the player screen has to leave: close, or open the screen that asks for [nextItemId].
 * [nextIndex] is the place of that item in the queue, where playback continues.
 */
sealed interface EndOfItemEvent {
	data object Close : EndOfItemEvent

	/** The last item was watched to its end: the player closes too, unless there is something to suggest. */
	data object Finished : EndOfItemEvent
	data class NextUp(val nextItemId: UUID, val nextIndex: Int) : EndOfItemEvent
	data class StillWatching(val nextItemId: UUID, val nextIndex: Int) : EndOfItemEvent
}

/**
 * Decides what follows a video that ended in the new player, before the queue moves on, like the legacy player on completion.
 *
 * Who does what: the queue asks here once per ended entry and is the only one that moves on. When playback should not go on, this
 * service stops it (which clears the queue, so nothing can roll on, whether a screen listens or not) and tells the player screen
 * with [events]. Items the user skips or stops never get here.
 *
 * The music path (see [isMusicPath]) moves on as before, with its playback order and repeat mode. A live channel that ends, because the
 * server closed it, stops: the entries around it are other channels and not what comes next.
 *
 * Watched episodes are counted by [org.jellyfin.androidtv.ui.InteractionTrackerViewModel] while the backend reports the end, so
 * [stillWatchingDue] already includes this one.
 */
class EndOfItemService(
	private val nextUpBehavior: () -> NextUpBehavior,
	private val stillWatchingDue: () -> Boolean,
	/** The same before the end, for an item of this length that is not counted yet. */
	private val stillWatchingDueAfter: (Duration, UUID?) -> Boolean,
	private val sleepTimerEndsAt: (UUID?) -> Boolean = SleepTimer::consumeAtEndOf,
	private val isPart: (UUID?) -> Boolean = { false },
) : PlayerService(), EntryEndInterceptor {
	private val _events = MutableSharedFlow<EndOfItemEvent>(extraBufferCapacity = 1)

	/** Nothing is replayed: only the player screen that is open when the item ends acts on it. */
	val events: SharedFlow<EndOfItemEvent> = _events.asSharedFlow()

	/** Place and title of the entry before. */
	private var before: Pair<Int, UUID?>? = null

	override suspend fun onInitialize() {
		coroutineScope.launch(Dispatchers.Main) {
			manager.queue.entry.collect { entry -> onEntry(manager.queue.entryIndex.value, entry?.baseItem?.id) }
		}
	}

	/** Skipped on to the next file of the title: "at the end" of it is not over. */
	internal fun onEntry(index: Int, item: UUID?) {
		val last = before
		before = index to item
		if (last != null && item != null && index == last.first + 1 && isPart(item)) SleepTimer.moveEnd(last.second, item)
	}

	override suspend fun onEntryEnd(entry: QueueEntry): EntryEndAction = onEntryEnd(entry, manager.queue, state)

	/** The sleep timer is left out: it is used up when asked, and may still be turned off. */
	override suspend fun stopsAfter(entry: QueueEntry): Boolean = stopsAfter(entry, manager.queue)

	internal suspend fun stopsAfter(entry: QueueEntry, queue: Queue): Boolean {
		if (entry.isLiveChannel) return true
		if (isMusicPath(entry)) return false

		return endOfItemAction(
			type = entry.baseItem?.type,
			hasNext = true,
			sleepTimerEndsHere = { false },
			stillWatchingDue = stillWatchingDueAfter(entry.baseItem?.runTimeTicks?.ticks ?: Duration.ZERO, entry.baseItem?.id),
			nextUpBehavior = nextUpBehavior(),
			nextIsPart = isPart(queue.peekNext(usePlaybackOrder = false, useRepeatMode = false)?.baseItem?.id),
		) != EndOfItemAction.ADVANCE
	}

	internal suspend fun onEntryEnd(entry: QueueEntry, queue: Queue, player: PlayerState): EntryEndAction {
		if (isMusicPath(entry) && !entry.isLiveChannel) return EntryEndAction.ADVANCE

		val nextItem = if (entry.isLiveChannel) null else queue.peekNext(usePlaybackOrder = false, useRepeatMode = false)?.baseItem
		// Looking for the next entry may suspend: when the user moved on or stopped meanwhile, that counts and nothing may be consumed
		if (queue.entry.value !== entry) return EntryEndAction.HOLD

		val item = entry.baseItem
		var asleep = false
		val nextIsPart = isPart(nextItem?.id)
		// "At the end" of the title is at the end of its last file
		if (nextIsPart && nextItem != null) SleepTimer.moveEnd(item?.id, nextItem.id)
		val action = endOfItemAction(
			type = item?.type,
			hasNext = item != null && nextItem != null,
			sleepTimerEndsHere = { sleepTimerEndsAt(item?.id).also { asleep = it } },
			stillWatchingDue = stillWatchingDue(),
			nextUpBehavior = nextUpBehavior(),
			nextIsPart = nextIsPart,
		)
		Timber.i("Item ${item?.id} ended: $action")

		val nextIndex = queue.entryIndex.value + 1
		val event = when (action) {
			EndOfItemAction.ADVANCE -> return EntryEndAction.NEXT_IN_QUEUE
			EndOfItemAction.STOP -> if (asleep || entry.isLiveChannel) EndOfItemEvent.Close else EndOfItemEvent.Finished
			EndOfItemAction.NEXT_UP -> EndOfItemEvent.NextUp(requireNotNull(nextItem).id, nextIndex)
			EndOfItemAction.STILL_WATCHING -> EndOfItemEvent.StillWatching(requireNotNull(nextItem).id, nextIndex)
		}

		player.stop()
		_events.tryEmit(event)
		return EntryEndAction.HOLD
	}
}
