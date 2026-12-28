package org.jellyfin.playback.jellyfin.mediasegment

import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.playback.core.mediastream.MediaStreamService
import org.jellyfin.playback.core.plugin.PlayerService
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.core.timedevent.BlockActivation
import org.jellyfin.playback.core.timedevent.TimedEvent
import org.jellyfin.playback.core.timedevent.timedEvents
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.mediaSegmentsApi
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.extensions.ticks
import timber.log.Timber
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration

/**
 * Loads the media segments of the playing item and acts on them per segment type: skip, ask to skip (see [askToSkip]) or nothing.
 * [segmentActions] is read for each entry when it starts, so changed preferences apply from the next item on and the actions may
 * differ per entry, e.g. for music.
 */
class MediaSegmentService(
	private val api: ApiClient,
	private val segmentActions: (QueueEntry) -> Map<MediaSegmentType, MediaSegmentAction>,
	private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
) : PlayerService() {
	companion object {
		/** An item that is not further than this when its segments arrive started at its beginning, not where the user was. */
		private val LATE_START = 15.seconds

		const val TIMED_EVENT_PREFIX = "MediaSegment:"
	}

	private val _askToSkip = MutableSharedFlow<MediaSegmentAskEvent>(extraBufferCapacity = 16)

	/**
	 * Offers to skip segments with the [MediaSegmentAction.ASK_TO_SKIP] action. Nothing is replayed: only a collecting UI sees them.
	 */
	val askToSkip: SharedFlow<MediaSegmentAskEvent> = _askToSkip.asSharedFlow()

	private val askTracker = MediaSegmentAskTracker()

	@OptIn(ExperimentalCoroutinesApi::class)
	override suspend fun onInitialize() {
		// Load media segments for an item as soon as it becomes the currently playing item
		manager.queue.entry
			// The player drops the blocks of the previous item without deactivating them, so withdraw its offer here
			.withdrawOfferOnChange(askTracker) { event -> _askToSkip.tryEmit(event) }
			// Latest: the request for the item before must not hold up this one
			.mapLatest { entry ->
				val actions = segmentActions(entry)
				fetchMediaSegments(entry, actions)
				// The preloading adds its own event to the same list there
				withContext(mainDispatcher) { createTimedEvents(entry, actions) }
				activateMissedSegments(entry)
			}
			.launchIn(coroutineScope)
	}

	/**
	 * Skip [segment] now, e.g. after the user accepted a [MediaSegmentAskEvent.Show]. Does nothing when [segment] belongs to another
	 * item than the playing one, e.g. an offer accepted just after the next item started.
	 */
	fun skip(segment: MediaSegmentDto) {
		coroutineScope.launch(mainDispatcher) {
			val playingItemId = manager.queue.entry.value?.baseItem?.id
			if (!MediaSegmentAskTracker.belongsTo(segment, playingItemId)) return@launch
			manager.state.skipTo(segment.endTicks.ticks)
		}
	}

	/** The part of the playing item around [position] that can be skipped, also when it was not offered (any more). */
	fun skippableAt(position: Duration): MediaSegmentDto? {
		val entry = manager.queue.entry.value ?: return null
		val segments = entry.mediaSegments?.takeIf { it.isNotEmpty() } ?: return null
		val actions = segmentActions(entry)
		return segments.firstOrNull { segment ->
			position >= segment.startTicks.ticks && position < segment.endTicks.ticks &&
				MediaSegmentDecision.decide(segment, actions) != MediaSegmentAction.NOTHING
		}
	}

	/**
	 * A preloaded item starts before its segments are there, and the player only tells of a block when it passes the start: make up
	 * for one that began already.
	 */
	private suspend fun activateMissedSegments(entry: QueueEntry) = withContext(mainDispatcher) {
		if (manager.getService<MediaStreamService>()?.currentStream?.value?.queueEntry !== entry) return@withContext
		val position = state.positionInfo.active
		if (position > LATE_START) return@withContext

		entry.timedEvents.orEmpty()
			.filterIsInstance<TimedEvent.Block>()
			.filter { it.key?.startsWith(TIMED_EVENT_PREFIX) == true && it.start < position && it.end > position }
			.forEach { it.onActivate?.invoke(BlockActivation.Natural(position)) }
	}

	private suspend fun fetchMediaSegments(entry: QueueEntry, actions: Map<MediaSegmentType, MediaSegmentAction>) {
		// Already has media segments!
		if (entry.mediaSegments != null) return

		// Nothing would act on them
		if (actions.values.none { it != MediaSegmentAction.NOTHING }) return

		// BaseItem doesn't exist
		val baseItem = entry.baseItem ?: return

		// Get via API
		// A failed request only means no skip buttons, it must not end playback
		entry.mediaSegments = try {
			api.mediaSegmentsApi.getItemSegments(baseItem.id).content.items
		} catch (err: ApiClientException) {
			Timber.w(err, "Unable to load media segments for ${baseItem.id}")
			return
		}
	}

	private fun createTimedEvents(entry: QueueEntry, actions: Map<MediaSegmentType, MediaSegmentAction>) {
		val events = entry.timedEvents
			?.toMutableList()
			?: mutableListOf()

		// Remove existing media segments
		events.removeAll { event -> event.key?.startsWith(TIMED_EVENT_PREFIX) == true }

		// Add current media segments
		val mediaSegments = entry.mediaSegments.orEmpty()
		for (mediaSegment in mediaSegments) {
			val timedEvent = mediaSegment.asTimedEvent(MediaSegmentDecision.decide(mediaSegment, actions))
			if (timedEvent != null) events.add(timedEvent)
		}

		// Set new timed events
		entry.timedEvents = events.ifEmpty { null }
	}

	private fun MediaSegmentDto.asTimedEvent(action: MediaSegmentAction): TimedEvent? = when (action) {
		MediaSegmentAction.NOTHING -> null

		MediaSegmentAction.SKIP -> TimedEvent.Block(
			key = "$TIMED_EVENT_PREFIX$id",
			start = startTicks.ticks,
			end = endTicks.ticks,
			onActivate = { metadata ->
				if (metadata is BlockActivation.Natural) skip(this)
			}
		)

		MediaSegmentAction.ASK_TO_SKIP -> TimedEvent.Block(
			key = "$TIMED_EVENT_PREFIX$id",
			start = startTicks.ticks,
			end = endTicks.ticks,
			onActivate = { metadata ->
				if (metadata is BlockActivation.Natural) _askToSkip.tryEmit(askTracker.show(this))
			},
			onDeactivate = {
				_askToSkip.tryEmit(askTracker.hide(this))
			}
		)
	}
}

/**
 * Withdraws the offer [tracker] still shows on every change of the playing item, including the end of playback (null, e.g. after stop
 * or the last item), where the player may not deactivate the block either. Passes on the new item when there is one.
 */
internal fun <T : Any> Flow<T?>.withdrawOfferOnChange(
	tracker: MediaSegmentAskTracker,
	emit: (MediaSegmentAskEvent.Hide) -> Unit,
): Flow<T> = onEach { tracker.withdraw()?.let(emit) }.filterNotNull()

/**
 * Remembers the segment whose skip offer is showing. The player calls the block callbacks on its own thread while item changes arrive
 * on the service scope, hence the atomic reference.
 */
internal class MediaSegmentAskTracker {
	companion object {
		/**
		 * Whether [segment] may be skipped while the item with [playingItemId] plays.
		 */
		fun belongsTo(segment: MediaSegmentDto, playingItemId: UUID?): Boolean = segment.itemId == playingItemId
	}

	private val shown = AtomicReference<MediaSegmentDto?>(null)

	fun show(segment: MediaSegmentDto): MediaSegmentAskEvent.Show {
		shown.set(segment)
		return MediaSegmentAskEvent.Show(segment)
	}

	fun hide(segment: MediaSegmentDto): MediaSegmentAskEvent.Hide {
		shown.compareAndSet(segment, null)
		return MediaSegmentAskEvent.Hide(segment)
	}

	/**
	 * The playing item changed or playback ended: returns the [MediaSegmentAskEvent.Hide] for an offer that is still showing,
	 * or null when none is.
	 */
	fun withdraw(): MediaSegmentAskEvent.Hide? = shown.getAndSet(null)?.let { MediaSegmentAskEvent.Hide(it) }
}
