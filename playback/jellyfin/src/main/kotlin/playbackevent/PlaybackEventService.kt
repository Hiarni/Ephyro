package org.jellyfin.playback.jellyfin.playbackevent

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.plus
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamFailureHandler
import org.jellyfin.playback.core.mediastream.MediaStreamService
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.mediastream.mediaStream
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.jellyfin.mediastream.MissingItemException
import org.jellyfin.playback.jellyfin.mediastream.StreamRestartService
import org.jellyfin.playback.jellyfin.mediastream.isLiveTvChannel
import org.jellyfin.playback.jellyfin.queue.TranscodePolicy
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.isVideoPlayback
import org.jellyfin.playback.jellyfin.queue.streamOptions
import timber.log.Timber
import kotlin.time.Duration

/**
 * Reacts to what goes wrong while the video player plays, like the legacy player: a player error is retried with fewer ways of
 * playing (see [PlaybackErrorPolicy]), and everything the user has to know goes out as a [PlaybackEvent] instead of a black screen
 * or a silent jump to the next entry.
 *
 * The messages are only for entries of the video player (see [isVideoPlayback]). The music path has no screen for them and skips
 * what it cannot play, but only [MAX_MUSIC_SKIPS] in a row: with the server gone every song fails, and the queue would be lost.
 */
class PlaybackEventService(
	private val streamRestartService: StreamRestartService,
	private val errorPolicy: PlaybackErrorPolicy = PlaybackErrorPolicy(),
	private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
) : MediaStreamFailureHandler() {
	private val _events = MutableSharedFlow<PlaybackEvent>(extraBufferCapacity = 16)

	/** Nothing is replayed: collect before filling the queue, an entry can fail before the first frame of the screen. */
	val events: SharedFlow<PlaybackEvent> = _events.asSharedFlow()

	// Main thread only. The entry the transcode notice was shown for last, a retry must not repeat it
	private var noticeEntry: QueueEntry? = null

	// Main thread only. Songs skipped since one played
	private var musicSkips = 0

	override suspend fun onInitialize() {
		// Posting, not immediate: the backend reports the error from inside its player callback, restarting there would nest
		state.backendEvents
			.filterIsInstance<PlayerBackendEvent.PlayStateChanged>()
			.onEach { event ->
				val stream = event.stream
				if (event.state == PlayState.PLAYING) musicSkips = 0
				if (event.state == PlayState.ERROR && stream != null) onPlayerError(stream, event.position)
			}
			.launchIn(coroutineScope + mainDispatcher)

		manager.getService<MediaStreamService>()?.currentStream
			?.onEach { stream -> onStreamChanged(stream) }
			?.launchIn(coroutineScope + mainDispatcher)
	}

	private suspend fun onPlayerError(stream: PlayableMediaStream, position: Duration?) {
		val entry = stream.queueEntry
		if (!entry.isVideoPlayback) return onMusicError(stream)
		// Stopped or moved on since, or already on the way to another stream (a restart ends the old transcode, which can fail then)
		if (manager.queue.entry.value !== entry || entry.mediaStream !== stream || streamRestartService.isRestarting(entry)) return

		val live = entry.baseItem?.isLiveTvChannel == true
		val decision = errorPolicy.onError(entry, liveDirect = live && entry.streamOptions?.liveDirect == true)
		Timber.w("Player error at $position: $decision")

		when (decision) {
			is PlaybackErrorDecision.Retry -> {
				_events.tryEmit(PlaybackEvent.Retrying(entry, decision.liveDirectFailed))
				streamRestartService.restart(entry, position) { options ->
					options.copy(
						enableDirectPlay = decision.enableDirectPlay,
						enableDirectStream = decision.enableDirectStream,
						allowStreamCopy = decision.allowStreamCopy,
						liveDirect = options.liveDirect && !decision.liveDirectFailed,
					)
				}
			}

			PlaybackErrorDecision.GiveUp -> _events.tryEmit(PlaybackEvent.TooManyErrors(entry))
		}
	}

	private suspend fun onMusicError(stream: PlayableMediaStream) {
		val entry = stream.queueEntry
		if (manager.queue.entry.value !== entry || entry.mediaStream !== stream || musicSkips >= MAX_MUSIC_SKIPS) return
		musicSkips++
		Timber.w("Player error, going on with the next song ($musicSkips)")
		manager.queue.next()
	}

	private fun onStreamChanged(stream: PlayableMediaStream?) {
		if (stream == null) {
			noticeEntry = null
			errorPolicy.reset()
			return
		}

		val entry = stream.queueEntry
		if (!entry.isVideoPlayback || entry === noticeEntry) return
		if (stream.conversionMethod != MediaConversionMethod.Transcode) return
		// Live TV is always converted by the server: a notice on every channel switch would only annoy
		if (entry.baseItem?.isLiveTvChannel == true) return

		noticeEntry = entry
		_events.tryEmit(
			PlaybackEvent.TranscodeNotice(
				entry = entry,
				reasons = stream.transcodeReasons,
				bySetting = entry.streamOptions?.transcodePolicy == TranscodePolicy.ALWAYS,
			)
		)
	}

	override fun handlesFailure(entry: QueueEntry): Boolean = entry.isVideoPlayback

	override suspend fun onStreamFailure(entry: QueueEntry, error: Throwable?) {
		if (error is MissingItemException) {
			val hasNext = manager.queue.peekNext(usePlaybackOrder = true, useRepeatMode = false) != null
			// Looking ahead can load entries, the user may be somewhere else now
			if (manager.queue.entry.value === entry) _events.tryEmit(PlaybackEvent.ItemMissing(entry, hasNext))
		} else {
			_events.tryEmit(PlaybackEvent.StreamFailed(entry, StreamFailure.of(error)))
		}
	}

	private companion object {
		const val MAX_MUSIC_SKIPS = 2
	}
}
