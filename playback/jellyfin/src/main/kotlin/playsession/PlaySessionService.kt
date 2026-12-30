package org.jellyfin.playback.jellyfin.playsession

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamStopReporter
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.mediastream.mediaStream
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.model.RepeatMode
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.seek.missedStart
import org.jellyfin.playback.jellyfin.track.PlaybackTracks
import org.jellyfin.playback.jellyfin.track.TrackSelectionService
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.PlayMethod
import org.jellyfin.sdk.model.api.PlaybackOrder
import org.jellyfin.sdk.model.api.PlaybackProgressInfo
import org.jellyfin.sdk.model.api.PlaybackStartInfo
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import org.jellyfin.sdk.model.api.QueueItem
import org.jellyfin.sdk.model.api.RepeatMode as SdkRepeatMode
import org.jellyfin.sdk.model.extensions.inWholeTicks
import timber.log.Timber
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** The server only stores the position it was told: this much is lost when the TV loses its power. */
internal val PROGRESS_INTERVAL = 5.seconds

/** Keeps the session, and with it a transcode, alive: the server ends both without a report for a few minutes. */
internal val PAUSED_PROGRESS_INTERVAL = 15.seconds

class PlaySessionService(
	private val api: ApiClient,
	private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
	private val reportDispatcher: CoroutineDispatcher = Dispatchers.Default,
	/** Whether an item watched to the end may be marked as watched. */
	private val marksWatched: (BaseItemDto) -> Boolean = { true },
	/** The same access, that stays with the account while the client goes to the next user. */
	private val accountOf: (ApiClient) -> ApiClient = { it },
	/** Repeats the stops the server could not be told. */
	private val lostStops: LostStops? = null,
	/** The server knows about the stop of the stream (told), or could not be told now. */
	private val onStopReported: (entry: QueueEntry, told: Boolean) -> Unit = { _, _ -> },
) : MediaStreamStopReporter() {
	/** One report at a time: a progress that arrives after the stop would start the session on the server again. */
	private val reports = Mutex()
	private var lastReportedStream: PlayableMediaStream? = null
	private var lastReportedPlayState: PlayState? = null
	private var lastStopTold = true
	private val stoppedStream = MutableStateFlow<PlayableMediaStream?>(null)

	override suspend fun awaitStopReported(stream: PlayableMediaStream) {
		stoppedStream.first { it == stream }
	}

	override suspend fun onInitialize() {
		coroutineScope.launch(reportDispatcher) { reportProgressRegularly() }

		state.backendEvents
			.onEach { event -> reports.withLock { report(event) } }
			.launchIn(coroutineScope + reportDispatcher)
	}

	private suspend fun report(event: PlayerBackendEvent) {
		when (event) {
			is PlayerBackendEvent.PlayStateChanged -> {
				val stream = event.stream ?: return
				val position = event.position ?: return

				when (event.state) {
					PlayState.PLAYING -> onPlayStatePlaying(stream, position)
					PlayState.PAUSED -> onPlayStatePaused(stream, position)
					PlayState.STOPPED, PlayState.ERROR -> sendStreamStop(stream, position)
				}
			}

			is PlayerBackendEvent.MediaStreamEnded -> {
				sendStreamStop(event.stream, event.position)
				// Watched: the next time counts from the beginning
				event.stream.queueEntry.missedStart = null
			}

			is PlayerBackendEvent.MediaStreamReplaced -> sendStreamStop(event.stream, event.position)
			is PlayerBackendEvent.VideoSizeChanged -> Unit
		}
	}

	private suspend fun reportProgressRegularly(): Unit = state.playState.collectLatest { playState ->
		val interval = when (playState) {
			PlayState.PLAYING -> PROGRESS_INTERVAL
			PlayState.PAUSED -> PAUSED_PROGRESS_INTERVAL
			PlayState.STOPPED, PlayState.ERROR -> return@collectLatest
		}

		while (true) {
			delay(interval)
			// A report on its way is finished, so that the next one waits for it
			withContext(NonCancellable) { sendProgress() }
		}
	}

	/** Report where the playing stream is. Nothing is reported before its start or after its stop. */
	private suspend fun sendProgress() = reports.withLock {
		if (lastReportedPlayState != PlayState.PLAYING && lastReportedPlayState != PlayState.PAUSED) return@withLock

		val (stream, position, playState) = withContext(mainDispatcher) {
			Triple(manager.queue.entry.value?.mediaStream, state.positionInfo.active, state.playState.value)
		}
		if (stream == null || stream !== lastReportedStream) return@withLock
		if (playState != PlayState.PLAYING && playState != PlayState.PAUSED) return@withLock

		sendStreamUpdate(stream, position, paused = playState == PlayState.PAUSED)
	}

	/**
	 * The position the server is to remember. A file without an index, that the server may not repack either, starts at its beginning: the
	 * position to resume at is not lost for that, only a later one replaces it.
	 */
	private fun PlayableMediaStream.toRemember(position: Duration): Duration =
		maxOf(position, queueEntry.missedStart.takeIf { conversionMethod == MediaConversionMethod.None } ?: Duration.ZERO)

	private suspend fun onPlayStatePlaying(stream: PlayableMediaStream, position: Duration) {
		if (lastReportedStream === stream && lastReportedPlayState == PlayState.PAUSED) {
			lastReportedPlayState = PlayState.PLAYING
			sendStreamUpdate(stream, position, paused = false)
		} else {
			sendStreamStart(stream, position)
		}
	}

	private suspend fun onPlayStatePaused(stream: PlayableMediaStream, position: Duration) {
		// Another quality chosen in a pause: the new stream may not play for long, the server has to know it
		if (lastReportedStream !== stream && lastReportedStream?.queueEntry === stream.queueEntry) sendStreamStart(stream, position)
		if (lastReportedStream !== stream || lastReportedPlayState != PlayState.PLAYING) return
		lastReportedPlayState = PlayState.PAUSED
		sendStreamUpdate(stream, position, paused = true)
	}

	private val MediaConversionMethod.playMethod
		get() = when (this) {
			MediaConversionMethod.None -> PlayMethod.DIRECT_PLAY
			MediaConversionMethod.Remux -> PlayMethod.DIRECT_STREAM
			MediaConversionMethod.Transcode -> PlayMethod.TRANSCODE
		}

	private val RepeatMode.remoteRepeatMode
		get() = when (this) {
			RepeatMode.NONE -> SdkRepeatMode.REPEAT_NONE
			RepeatMode.REPEAT_ENTRY_ONCE -> SdkRepeatMode.REPEAT_ONE
			RepeatMode.REPEAT_ENTRY_INFINITE -> SdkRepeatMode.REPEAT_ALL
		}

	suspend fun sendUpdateIfActive() {
		coroutineScope.launch(reportDispatcher) { sendProgress() }
	}

	/** The playing tracks of [stream], null for music and for a stream that is no longer the playing one. */
	private fun tracksOf(stream: PlayableMediaStream): PlaybackTracks? =
		manager.getService<TrackSelectionService>()?.tracks?.value?.takeIf { it.entry === stream.queueEntry }

	private suspend fun getQueue(): List<QueueItem> = withContext(mainDispatcher) {
		// The queues are lazy loaded so we only load a small amount of items to set as queue on the
		// backend. Peeking can load entries into the queue, which is only changed on the main thread.
		manager.queue
			.peekNext(15)
			.mapNotNull { it.baseItem }
			.map { QueueItem(id = it.id, playlistItemId = it.playlistItemId) }
	}

	private suspend fun sendStreamStart(stream: PlayableMediaStream, position: Duration) {
		if (lastReportedStream === stream && lastReportedPlayState == PlayState.PLAYING) return
		lastReportedStream = stream
		lastReportedPlayState = PlayState.PLAYING

		val item = stream.queueEntry.baseItem ?: return
		lostStops?.forget(api.accessToken, item.id)
		val tracks = tracksOf(stream)

		Timber.d("Reporting playback start for ${item.id} at $position")
		runCatching {
			api.playStateApi.reportPlaybackStart(
				PlaybackStartInfo(
					itemId = item.id,
					playSessionId = stream.identifier,
					playlistItemId = item.playlistItemId,
					mediaSourceId = stream.mediaSourceId,
					liveStreamId = stream.liveStreamId,
					audioStreamIndex = tracks?.selectedAudio,
					subtitleStreamIndex = tracks?.selectedSubtitle,
					canSeek = true,
					isMuted = state.volume.muted,
					volumeLevel = (state.volume.volume * 100).roundToInt(),
					isPaused = false,
					aspectRatio = state.videoSize.value.aspectRatio.toString(),
					positionTicks = stream.toRemember(position).inWholeTicks,
					playMethod = stream.conversionMethod.playMethod,
					repeatMode = state.repeatMode.value.remoteRepeatMode,
					nowPlayingQueue = getQueue(),
					playbackOrder = when (state.playbackOrder.value) {
						org.jellyfin.playback.core.model.PlaybackOrder.DEFAULT -> PlaybackOrder.DEFAULT
						org.jellyfin.playback.core.model.PlaybackOrder.SHUFFLE -> PlaybackOrder.SHUFFLE
					}
				)
			)
		}.onFailure { error -> Timber.w(error, "Failed to send playback start event") }
	}

	private suspend fun sendStreamUpdate(stream: PlayableMediaStream, position: Duration, paused: Boolean) {
		val item = stream.queueEntry.baseItem ?: return
		val tracks = tracksOf(stream)

		Timber.d("Reporting playback progress for ${item.id} at $position")
		runCatching {
			api.playStateApi.reportPlaybackProgress(
				PlaybackProgressInfo(
					itemId = item.id,
					playSessionId = stream.identifier,
					playlistItemId = item.playlistItemId,
					mediaSourceId = stream.mediaSourceId,
					liveStreamId = stream.liveStreamId,
					audioStreamIndex = tracks?.selectedAudio,
					subtitleStreamIndex = tracks?.selectedSubtitle,
					canSeek = true,
					isMuted = state.volume.muted,
					volumeLevel = (state.volume.volume * 100).roundToInt(),
					isPaused = paused,
					aspectRatio = state.videoSize.value.aspectRatio.toString(),
					positionTicks = stream.toRemember(position).inWholeTicks,
					playMethod = stream.conversionMethod.playMethod,
					repeatMode = state.repeatMode.value.remoteRepeatMode,
					nowPlayingQueue = getQueue(),
					playbackOrder = when (state.playbackOrder.value) {
						org.jellyfin.playback.core.model.PlaybackOrder.DEFAULT -> PlaybackOrder.DEFAULT
						org.jellyfin.playback.core.model.PlaybackOrder.SHUFFLE -> PlaybackOrder.SHUFFLE
					}
				)
			)
		}.onFailure { error -> Timber.w(error, "Failed to send playback update event") }
	}

	private suspend fun sendStreamStop(stream: PlayableMediaStream, position: Duration) {
		val told = reportStreamStop(stream, position)
		stoppedStream.value = stream
		onStopReported(stream.queueEntry, told)
	}

	/** False when the server could not be told. */
	private suspend fun reportStreamStop(stream: PlayableMediaStream, position: Duration): Boolean {
		if (lastReportedStream === stream && lastReportedPlayState == PlayState.STOPPED) return lastStopTold
		lastReportedStream = stream
		lastReportedPlayState = PlayState.STOPPED
		lastStopTold = true

		val item = stream.queueEntry.baseItem ?: return true

		Timber.d("Reporting playback stop for ${item.id} at $position")
		// The live stream id makes the server close the live stream, which frees the tuner (legacy ReportingHelper)
		val info = PlaybackStopInfo(
			itemId = item.id,
			playSessionId = stream.identifier,
			playlistItemId = item.playlistItemId,
			mediaSourceId = stream.mediaSourceId,
			liveStreamId = stream.liveStreamId,
			positionTicks = stream.toRemember(position).inWholeTicks,
			failed = false,
			nowPlayingQueue = getQueue(),
		)
		val account = accountOf(api)
		val error = runCatching { api.playStateApi.reportPlaybackStopped(info) }.exceptionOrNull()
		if (error == null) {
			withdrawWatchedMark(item)
			return true
		}

		Timber.w(error, "Failed to send playback stop event")
		lastStopTold = false
		if (error.mayPass()) lostStops?.retry(account.accessToken, item.id) {
			reports.withLock { account.playStateApi.reportPlaybackStopped(info) }
			withdrawWatchedMark(item, account)
			onStopReported(stream.queueEntry, true)
		}
		return false
	}

	private suspend fun withdrawWatchedMark(item: BaseItemDto, api: ApiClient = this.api) {
		if (item.userData?.played != true && !marksWatched(item)) {
			runCatching { api.withdrawWatchedMark(item.id) }
				.onFailure { error -> Timber.w(error, "Failed to withdraw the watched mark") }
		}
	}
}
