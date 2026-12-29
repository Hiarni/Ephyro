package org.jellyfin.playback.core.mediastream

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.playback.core.element.ElementKey
import org.jellyfin.playback.core.element.element
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.plugin.PlayerCommandHandler
import org.jellyfin.playback.core.queue.EntryEndInterceptor
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.core.timedevent.TimedEvent
import org.jellyfin.playback.core.timedevent.addTimedEvent
import org.jellyfin.playback.core.timedevent.timedEvents
import timber.log.Timber
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private val spentMediaStreamKey = ElementKey<PlayableMediaStream>("SpentMediaStream")

/**
 * The stream of this entry that must not be played again, see [MediaStreamService]. Kept on the entry, not in the long-lived
 * service, so it goes away with the entry when the queue is cleared.
 */
private var QueueEntry.spentStream by element(spentMediaStreamKey)

/** What came of [MediaStreamService.refreshStream]. */
enum class StreamRefresh {
	/** The new stream was handed to the backend. */
	REPLACED,

	/** There is no new stream, the old one plays on. */
	KEPT,

	/** There is no new stream and the old one is over, or another entry or request came in between. */
	NONE,
}

/**
 * Resolves the stream of the current queue entry and hands it to the backend, and preloads the next one.
 *
 * Every request for a stream gets a number, raised again on each entry change and on stop. An answer that arrives after a
 * newer request (quick next/previous or channel switching, or a stop while resolving) never starts playback: the newest
 * request wins, like the legacy player's stream request counter. A late answer that opened a live stream closes it again
 * through the [MediaStreamReleaser] resolvers, so no tuner stays busy.
 *
 * A stream that cannot be played again (a live stream once handed to the backend, a stream replaced by [refreshStream]) stays
 * on its entry until a new one replaces it: the backend may still play it, and its stop report needs it to close the live
 * stream on the server. Playing or preloading the entry again resolves a new stream instead.
 *
 * A live stream is never preloaded: it would stay open on the server, with its tuner, when the entry is never played (a stop
 * or a jump elsewhere clears the queue without a stop report for it). Preloading closes it again, playing opens a new one.
 * For the same reason a channel is asked for only after the one before stopped and the server was told so
 * ([MediaStreamStopReporter]): with a single tuner it would be refused otherwise. When it is refused while a channel that was
 * switched past is still opening, it is asked for once more after that one was closed.
 * Nothing is preloaded while a live channel plays ([isLiveChannel]): it has no end to prepare for, and its duration, if any, is
 * only the window that can be sought in. The preload would open the next channel, and take a second tuner, again and again.
 *
 * When no stream can be resolved for the current entry the [MediaStreamFailureHandler] service is asked first; entries it does
 * not handle are skipped, but only [MAX_SKIPS] in a row: with the server gone every one fails, and the place in the queue would be
 * lost. Play asks for the entry it stopped at again.
 */
class MediaStreamService internal constructor(
	private val mediaStreamResolvers: Collection<MediaStreamResolver>,
	private val preloadDuration: Duration,
	// The main thread in the app, replaceable so the request logic can run in JVM tests
	private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
	private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
	private val entryEndInterceptor: EntryEndInterceptor? = null,
) : PlayerCommandHandler() {
	private companion object {
		private const val MAX_SKIPS = 2
		private const val TIMED_EVENT_PRELOAD = "MediaStreamServicePreloadNext"

		/** A stop report that takes longer must not keep the next channel from starting. */
		private val STOP_REPORT_TIMEOUT = 5.seconds
	}

	// Main thread only: the number of the newest stream request and the entry it is for
	private var requestCounter = 0
	private var currentEntry: QueueEntry? = null

	// Main thread only: entries skipped since one had a stream, and the entry it stopped at for want of one
	private var skips = 0
	private var failedEntry: QueueEntry? = null

	// Main thread only: runs until the server knows that the last live stream stopped
	private var liveStreamStop: Job? = null

	// Main thread only: requests for channels that are not answered yet, or whose late answer is still being closed
	private val openLiveRequests = mutableSetOf<Job>()

	private val _currentStream = MutableStateFlow<PlayableMediaStream?>(null)

	/**
	 * The stream last handed to the backend, null when playback stopped. While the next entry is still resolving this is the
	 * stream of the entry before, like in the backend. Set in the main thread step that hands the stream over.
	 */
	val currentStream: StateFlow<PlayableMediaStream?> = _currentStream.asStateFlow()

	override suspend fun onInitialize() {
		manager.queue.entry.onEach { entry ->
			Timber.d("Queue entry changed to $entry")

			currentEntry = entry
			failedEntry = null
			val request = ++requestCounter

			if (entry == null) {
				stopBackend()
			} else {
				// Undispatched: a stream that is already known goes to the backend in this step, like before
				coroutineScope.launch(mainDispatcher, start = CoroutineStart.UNDISPATCHED) {
					playEntry(entry, request)
					entry.ensurePreloadTimedEvent()
				}
			}
		}.launchIn(coroutineScope + mainDispatcher)
	}

	/**
	 * Resolve the stream of [entry] again, for example to play other tracks while transcoding, and play it when [entry] is still
	 * the current entry. The old stream is released first (a running transcode is stopped, best effort). [seekTo] is asked right
	 * before the new stream is handed over, while the backend still knows the old position; the new stream continues there, null
	 * leaves it at its start. A failure goes to the
	 * [MediaStreamFailureHandler]; without one, or with [keepOld] while the old stream, a file, plays, the backend goes on with that.
	 */
	suspend fun refreshStream(
		entry: QueueEntry,
		keepOld: Boolean = false,
		seekTo: () -> Duration? = { null },
	): StreamRefresh = withContext(mainDispatcher) {
		// Too late: raising the counter now would drop the request of the entry that is current
		if (currentEntry !== entry) return@withContext StreamRefresh.NONE

		val request = ++requestCounter

		// The old stream stays on the entry until the new one replaces it, the backend still plays it
		val oldStream = entry.mediaStream
		if (oldStream != null) {
			entry.spentStream = oldStream
			release(oldStream, MediaStreamReleaseReason.REFRESH)
			// A channel that failed is on its way to be reported as stopped
			if (oldStream.liveStreamId != null && hasStopped) awaitStopReported(oldStream)
		}

		val (stream, error) = resolveCurrent(entry, request) ?: return@withContext StreamRefresh.NONE
		if (stream == null) {
			// Only a file is still there after the release, a transcode or a channel was ended
			val file = oldStream?.takeIf { it.conversionMethod == MediaConversionMethod.None && it.liveStreamId == null }
			if (keepOld && file != null && _currentStream.value === file && !hasStopped) {
				Timber.i("No other stream for $entry, the old one plays on")
				entry.spentStream = null
				return@withContext StreamRefresh.KEPT
			}
			handleFailure(entry, error)
			return@withContext StreamRefresh.NONE
		}

		entry.handOver(stream, seekTo())
		StreamRefresh.REPLACED
	}

	/** The player goes on to stopped right after an error. */
	private val hasStopped get() = state.playState.value.let { it == PlayState.ERROR || it == PlayState.STOPPED }

	private fun isStale(request: Int, entry: QueueEntry) = request != requestCounter || currentEntry !== entry

	private fun stopBackend() {
		val liveStream = _currentStream.value?.takeIf { it.liveStreamId != null }
		requireNotNull(manager.backend).stop()
		_currentStream.value = null
		if (liveStream != null) liveStreamStop = coroutineScope.launch(mainDispatcher) { awaitStopReported(liveStream) }
	}

	private suspend fun awaitStopReported(stream: PlayableMediaStream) {
		val reporter = manager.getService<MediaStreamStopReporter>() ?: return
		withTimeoutOrNull(STOP_REPORT_TIMEOUT) { reporter.awaitStopReported(stream) }
			?: Timber.w("The stop of a live stream was not reported in time")
	}

	/** Stops the channel that plays and waits until the server closed it, so its tuner is free for the next one. */
	private suspend fun freeTuner() {
		if (_currentStream.value?.liveStreamId != null) stopBackend()
		liveStreamStop?.join()
	}

	/** Returns whether the failure handler took over, the backend is stopped then: nothing plays behind a message or a dialog. */
	private suspend fun handleFailure(entry: QueueEntry, error: Throwable?): Boolean {
		val handler = manager.getService<MediaStreamFailureHandler>()
		if (handler == null || !handler.handlesFailure(entry)) return false

		stopBackend()
		handler.onStreamFailure(entry, error)
		return true
	}

	private data class Resolution(val stream: PlayableMediaStream?, val error: Throwable? = null)

	/** The answer for the current [entry], null when a newer request than [request] overtook it: its stream is dropped then. */
	private suspend fun resolveCurrent(entry: QueueEntry, request: Int): Resolution? {
		if (!entry.isLiveChannel) return resolveUnlessStale(entry, request)

		val earlierRequests = openLiveRequests.toList()
		val ownRequest = Job()
		openLiveRequests += ownRequest
		try {
			val resolution = resolveUnlessStale(entry, request) ?: return null
			if (resolution.stream != null || earlierRequests.isEmpty()) return resolution

			// Maybe refused only because a channel that was switched past took the last tuner
			earlierRequests.joinAll()
			if (isStale(request, entry)) return null
			return resolveUnlessStale(entry, request)
		} finally {
			openLiveRequests -= ownRequest
			ownRequest.complete()
		}
	}

	private suspend fun resolveUnlessStale(entry: QueueEntry, request: Int): Resolution? {
		val resolution = resolve(entry)
		if (!isStale(request, entry)) return resolution

		if (resolution.stream != null) keepOrRelease(entry, resolution.stream)
		return null
	}

	private suspend fun resolve(entry: QueueEntry): Resolution {
		var error: Throwable? = null

		for (resolver in mediaStreamResolvers) {
			runCatching {
				withContext(ioDispatcher) {
					resolver.getStream(entry)
				}
			}.onSuccess { stream ->
				if (stream != null) return Resolution(stream)
			}.onFailure {
				if (it is CancellationException) throw it
				Timber.e(it, "Media stream resolver failed for $entry")
				error = it
			}
		}

		return Resolution(null, error)
	}

	private suspend fun release(stream: PlayableMediaStream, reason: MediaStreamReleaseReason) {
		for (releaser in mediaStreamResolvers.filterIsInstance<MediaStreamReleaser>()) {
			try {
				releaser.releaseStream(stream, reason)
			} catch (err: CancellationException) {
				throw err
			} catch (err: Exception) {
				Timber.w(err, "Unable to release $stream")
			}
		}
	}

	/**
	 * A late answer for [entry]: a stream with an open live stream is closed again, any other is kept on the entry like a
	 * preload, so playing the entry later needs no new request. Not while a newer request for the same entry runs: the backend
	 * still plays the stream on the entry, and this one was asked for with outdated options.
	 */
	private suspend fun keepOrRelease(entry: QueueEntry, stream: PlayableMediaStream) {
		Timber.i("Dropping stream for $entry: no longer the current entry")
		when {
			stream.liveStreamId != null || entry === currentEntry -> release(stream, MediaStreamReleaseReason.STALE)
			entry.playableStream == null -> entry.replaceStream(stream)
		}
	}

	/** The stream of this entry when it can be played (again), null when a new one must be resolved. */
	private val QueueEntry.playableStream: PlayableMediaStream?
		get() = mediaStream?.takeUnless { it === spentStream }

	// Only a stream that is not live or already spent is ever replaced: a live one is spent once handed over and never kept
	// unplayed (late answers and preloads close it), so no live stream is dropped here without a stop report
	private fun QueueEntry.replaceStream(stream: PlayableMediaStream) {
		spentStream = null
		mediaStream = stream
	}

	/**
	 * Set [stream] on this entry and hand it to the backend in one main thread step, callers waiting for the stream rely on it. It
	 * starts at [position] when there is one; [currentStream] tells of the stream after that.
	 */
	private fun QueueEntry.handOver(stream: PlayableMediaStream, position: Duration? = null) {
		if (mediaStream !== stream) replaceStream(stream)
		// The stop report of a live stream closes it on the server: playing the entry again needs a new one
		if (stream.liveStreamId != null) spentStream = stream
		skips = 0
		val backend = requireNotNull(manager.backend)
		backend.playItem(this)
		if (position != null) backend.seekTo(position)
		_currentStream.value = stream
	}

	private fun QueueEntry.ensurePreloadTimedEvent() {
		if (preloadDuration <= Duration.ZERO) return

		val hasEvent = timedEvents?.any { it.key == TIMED_EVENT_PRELOAD } == true
		if (hasEvent) return

		addTimedEvent(
			TimedEvent.Block(
				key = TIMED_EVENT_PRELOAD,
				start = -preloadDuration,
				end = Duration.INFINITE,
				onActivate = { preloadNextEntry() }
			)
		)
	}

	private suspend fun playEntry(entry: QueueEntry, request: Int) {
		val knownStream = entry.playableStream
		if (knownStream == null && entry.isLiveChannel) {
			freeTuner()
			if (isStale(request, entry)) return
		}

		val (stream, error) = if (knownStream != null) Resolution(knownStream) else resolveCurrent(entry, request) ?: return

		if (stream != null) {
			entry.handOver(stream)
		} else {
			Timber.e("Unable to resolve stream for entry $entry")

			if (handleFailure(entry, error)) return

			// A channel that fails (no free tuner) must not run through all the others
			if (!entry.isLiveChannel && skips < MAX_SKIPS && manager.queue.peekNext() != null) {
				skips++
				manager.queue.next(usePlaybackOrder = true, useRepeatMode = false)
			} else {
				skips = 0
				failedEntry = entry
				stopBackend()
			}
		}
	}

	override fun onPlay() {
		val entry = failedEntry?.takeIf { it === currentEntry } ?: return
		failedEntry = null
		val request = ++requestCounter
		coroutineScope.launch(mainDispatcher) { playEntry(entry, request) }
	}

	private fun preloadNextEntry() = coroutineScope.launch(mainDispatcher) {
		// Not from a live stream, see the class comment
		val endingEntry = currentEntry
		if (endingEntry?.isLiveChannel == true) return@launch
		// Playback stops there to ask: a preloaded stream would be thrown away, a transcode started for nothing
		if (endingEntry != null && entryEndInterceptor?.stopsAfter(endingEntry) == true) return@launch

		// Peek into the next item to preload
		val nextItem = manager.queue.peekNext() ?: return@launch

		// Preload media stream information, a spent stream is still played by the backend when the entry is the current one
		if (nextItem.playableStream == null) {
			if (nextItem === currentEntry) return@launch
			val request = requestCounter
			val stream = resolve(nextItem).stream ?: return@launch

			when {
				// Never preloaded, see the class comment
				stream.liveStreamId != null -> {
					Timber.i("Not preloading live stream of $nextItem")
					release(stream, MediaStreamReleaseReason.STALE)
					return@launch
				}

				// The entry is played meanwhile, with the stream its own request resolved
				nextItem === currentEntry -> {
					release(stream, MediaStreamReleaseReason.STALE)
					return@launch
				}

				// Overtaken by an entry change, a stop or a refresh: keep it like a late answer, the backend prepares nothing
				request != requestCounter -> {
					keepOrRelease(nextItem, stream)
					return@launch
				}

				nextItem.playableStream == null -> nextItem.replaceStream(stream)
			}
		}

		// Preload media in backend
		val backend = requireNotNull(manager.backend)
		backend.prepareItem(nextItem)
	}
}
