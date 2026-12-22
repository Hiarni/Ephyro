package org.jellyfin.playback.jellyfin.mediasegment

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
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

/**
 * Loads the media segments of the playing item and acts on them per segment type: skip, ask to skip (see [askToSkip]) or nothing.
 * [segmentActions] is read each time an item starts, so changed preferences apply from the next item on.
 */
class MediaSegmentService(
	private val api: ApiClient,
	private val segmentActions: () -> Map<MediaSegmentType, MediaSegmentAction>,
) : PlayerService() {
	/**
	 * Skip every segment of [skipTypes] automatically, as before the per-type actions.
	 */
	constructor(
		api: ApiClient,
		skipTypes: Set<MediaSegmentType>,
	) : this(api, skipAll(skipTypes))

	companion object {
		const val TIMED_EVENT_PREFIX = "MediaSegment:"

		private fun skipAll(types: Set<MediaSegmentType>): () -> Map<MediaSegmentType, MediaSegmentAction> {
			val actions = types.associateWith { MediaSegmentAction.SKIP }
			return { actions }
		}
	}

	private val _askToSkip = MutableSharedFlow<MediaSegmentAskEvent>(extraBufferCapacity = 16)

	/**
	 * Offers to skip segments with the [MediaSegmentAction.ASK_TO_SKIP] action. Nothing is replayed: only a collecting UI sees them.
	 */
	val askToSkip: SharedFlow<MediaSegmentAskEvent> = _askToSkip.asSharedFlow()

	override suspend fun onInitialize() {
		// Load media segments for an item as soon as it becomes the currently playing item
		manager.queue.entry
			.filterNotNull()
			.onEach { entry ->
				val actions = segmentActions()
				fetchMediaSegments(entry, actions)
				createTimedEvents(entry, actions)
			}
			.launchIn(coroutineScope)
	}

	/**
	 * Skip [segment] now, e.g. after the user accepted a [MediaSegmentAskEvent.Show].
	 */
	fun skip(segment: MediaSegmentDto) {
		coroutineScope.launch(Dispatchers.Main) {
			manager.state.seek(segment.endTicks.ticks)
		}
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
				if (metadata is BlockActivation.Natural) _askToSkip.tryEmit(MediaSegmentAskEvent.Show(this))
			},
			onDeactivate = {
				_askToSkip.tryEmit(MediaSegmentAskEvent.Hide(this))
			}
		)
	}
}
