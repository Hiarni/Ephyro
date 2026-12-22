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
import org.jellyfin.playback.core.element.ElementKey
import org.jellyfin.playback.core.element.element
import org.jellyfin.playback.core.plugin.PlayerService
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.core.timedevent.TimedEvent
import org.jellyfin.playback.core.timedevent.addTimedEvent
import org.jellyfin.playback.core.timedevent.timedEvents
import timber.log.Timber
import kotlin.time.Duration

private val spentMediaStreamKey = ElementKey<PlayableMediaStream>("SpentMediaStream")

/**
 * The stream of this entry that must not be played again, see [MediaStreamService]. Kept on the entry, not in the long-lived
 * service, so it goes away with the entry when the queue is cleared.
 */
private var QueueEntry.spentStream by element(spentMediaStreamKey)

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
 * Nothing is preloaded while a live channel plays ([isLiveChannel]): it has no end to prepare for, and its duration, if any, is
 * only the window that can be sought in. The preload would open the next channel, and take a second tuner, again and again.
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

			currentEntry = entry
			val request = ++requestCounter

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

		// The old stream stays on the entry until the new one replaces it, the backend still plays it
		val oldStream = entry.mediaStream
		if (oldStream != null) {
			entry.spentStream = oldStream
			release(oldStream, MediaStreamReleaseReason.REFRESH)
		}

		val stream = resolve(entry)
		if (isStale(request, entry)) {
			if (stream != null) keepOrRelease(entry, stream)
			return@withContext false
		}
		if (stream == null) return@withContext false

		entry.handOver(stream)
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

	/** Set [stream] on this entry and hand it to the backend in one main thread step, callers waiting for the stream rely on it. */
	private fun QueueEntry.handOver(stream: PlayableMediaStream) {
		if (mediaStream !== stream) replaceStream(stream)
		// The stop report of a live stream closes it on the server: playing the entry again needs a new one
		if (stream.liveStreamId != null) spentStream = stream
		requireNotNull(manager.backend).playItem(this)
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
		val knownStream = entry.playableStream
		val stream = knownStream ?: resolve(entry)

		if (isStale(request, entry)) {
			if (stream != null && stream !== knownStream) keepOrRelease(entry, stream)
			return
		}

		if (stream != null) {
			entry.handOver(stream)
		} else {
			Timber.e("Unable to resolve stream for entry $entry")

			// TODO: Somehow notify the user that we skipped an unplayable entry
			// A channel that fails (no free tuner) must not run through all the others
			if (!entry.isLiveChannel && manager.queue.peekNext() != null) {
				manager.queue.next(usePlaybackOrder = true, useRepeatMode = false)
			} else {
				backend.stop()
			}
		}
	}

	private fun preloadNextEntry() = coroutineScope.launch(mainDispatcher) {
		// Not from a live stream, see the class comment
		if (currentEntry?.isLiveChannel == true) return@launch

		// Peek into the next item to preload
		val nextItem = manager.queue.peekNext() ?: return@launch

		// Preload media stream information, a spent stream is still played by the backend when the entry is the current one
		if (nextItem.playableStream == null) {
			if (nextItem === currentEntry) return@launch
			val request = requestCounter
			val stream = resolve(nextItem) ?: return@launch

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
