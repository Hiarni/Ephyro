package org.jellyfin.playback.core.mediastream

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import org.jellyfin.playback.core.plugin.PlayerService
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.core.timedevent.TimedEvent
import org.jellyfin.playback.core.timedevent.addTimedEvent
import org.jellyfin.playback.core.timedevent.timedEvents
import timber.log.Timber
import kotlin.time.Duration

/**
 * Resolves the stream of the current queue entry and hands it to the backend, and preloads the next one.
 *
 * Every request for a stream gets a number, raised again on each entry change and on stop. An answer that arrives after a
 * newer request (quick next/previous or channel switching, or a stop while resolving) never starts playback: the newest
 * request wins, like the legacy player's stream request counter. A late answer that opened a live stream closes it again
 * through the [MediaStreamReleaser] resolvers, so no tuner stays busy.
 */
class MediaStreamService internal constructor(
	private val mediaStreamResolvers: Collection<MediaStreamResolver>,
	private val preloadDuration: Duration,
	// The main thread in the app, replaceable so the request logic can run in JVM tests
	private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
	private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : PlayerService() {
	private companion object {
		private const val TIMED_EVENT_PRELOAD = "MediaStreamServicePreloadNext"
	}

	// Main thread only: the number of the newest stream request and the entry it is for
	private var requestCounter = 0
	private var currentEntry: QueueEntry? = null

	override suspend fun onInitialize() {
		manager.queue.entry.onEach { entry ->
			Timber.d("Queue entry changed to $entry")

			val previousEntry = currentEntry
			currentEntry = entry
			val request = ++requestCounter

			// Its stop report closes the live stream on the server: playing the entry again needs a new one
			if (previousEntry != null && previousEntry !== entry) previousEntry.forgetLiveStream()

			if (entry == null) {
				val backend = requireNotNull(manager.backend)
				backend.stop()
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
	 * the current entry. The old stream is released first (a running transcode is stopped, best effort). The caller seeks to the
	 * position it wants afterwards. Returns true when the new stream was handed to the backend.
	 */
	suspend fun refreshStream(entry: QueueEntry): Boolean = withContext(mainDispatcher) {
		val request = ++requestCounter

		val oldStream = entry.mediaStream
		entry.mediaStream = null
		if (oldStream != null) release(oldStream, MediaStreamReleaseReason.REFRESH)

		val stream = resolve(entry)
		if (isStale(request, entry)) {
			if (stream != null) keepOrRelease(entry, stream)
			return@withContext false
		}
		if (stream == null) return@withContext false

		entry.mediaStream = stream
		requireNotNull(manager.backend).playItem(entry)
		true
	}

	private fun isStale(request: Int, entry: QueueEntry) = request != requestCounter || currentEntry !== entry

	private suspend fun resolve(entry: QueueEntry): PlayableMediaStream? = mediaStreamResolvers.firstNotNullOfOrNull { resolver ->
		runCatching {
			withContext(ioDispatcher) {
				resolver.getStream(entry)
			}
		}.onFailure {
			if (it is CancellationException) throw it
			Timber.e(it, "Media stream resolver failed for $entry")
		}.getOrNull()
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
	 * preload, so playing the entry later needs no new request.
	 */
	private suspend fun keepOrRelease(entry: QueueEntry, stream: PlayableMediaStream) {
		Timber.i("Dropping stream for $entry: no longer the current entry")
		when {
			stream.liveStreamId != null -> release(stream, MediaStreamReleaseReason.STALE)
			entry.mediaStream == null -> entry.mediaStream = stream
		}
	}

	private fun QueueEntry.forgetLiveStream() {
		if (mediaStream?.liveStreamId != null) mediaStream = null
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
		val backend = requireNotNull(manager.backend)
		val knownStream = entry.mediaStream
		val stream = knownStream ?: resolve(entry)

		if (isStale(request, entry)) {
			if (stream != null && stream !== knownStream) keepOrRelease(entry, stream)
			return
		}

		if (stream != null) {
			// Set and hand over in one main thread step, callers waiting for the stream rely on it
			entry.mediaStream = stream
			backend.playItem(entry)
		} else {
			Timber.e("Unable to resolve stream for entry $entry")

			// TODO: Somehow notify the user that we skipped an unplayable entry
			if (manager.queue.peekNext() != null) {
				manager.queue.next(usePlaybackOrder = true, useRepeatMode = false)
			} else {
				backend.stop()
			}
		}
	}

	private fun preloadNextEntry() = coroutineScope.launch(mainDispatcher) {
		// Peek into the next item to preload
		val nextItem = manager.queue.peekNext() ?: return@launch

		// Preload media stream information
		if (nextItem.mediaStream == null) {
			val stream = resolve(nextItem) ?: return@launch
			if (nextItem.mediaStream == null) nextItem.mediaStream = stream
		}

		// Preload media in backend
		val backend = requireNotNull(manager.backend)
		backend.prepareItem(nextItem)
	}
}
