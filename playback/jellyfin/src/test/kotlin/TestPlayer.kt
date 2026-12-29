package org.jellyfin.playback.jellyfin

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.PlayerState
import org.jellyfin.playback.core.backend.PlayerBackend
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamContainer
import org.jellyfin.playback.core.mediastream.MediaStreamService
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.mediastream.StartDelayService
import org.jellyfin.playback.core.mediastream.StreamRefresh
import org.jellyfin.playback.core.mediastream.mediaStream
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.model.PositionInfo
import org.jellyfin.playback.core.plugin.PlayerService
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.QueueService
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** What the services of this module see of the player, with everything they ask for recorded or answered by the test. */
internal class TestPlayer(private val job: Job) {
	val entry = MutableStateFlow<QueueEntry?>(null)
	val currentStream = MutableStateFlow<PlayableMediaStream?>(null)
	val events = MutableSharedFlow<PlayerBackendEvent>(extraBufferCapacity = 16)
	var next: QueueEntry? = null
	var startDelay: StartDelayService? = null

	/** How often the queue was told to go on. */
	var skips = 0
	val backend = mockk<PlayerBackend>(relaxed = true)
	var position = PositionInfo(active = 5.minutes, buffer = Duration.ZERO, duration = 90.minutes)

	/** One per refresh, in order: the entry and the position the new stream continues at once the test completes it. */
	class Refresh(
		val entry: QueueEntry,
		val keepOld: Boolean,
		val seekTo: () -> Duration?,
		/** Whether the new stream came. */
		val done: CompletableDeferred<Boolean> = CompletableDeferred(),
	) {
		/** Another entry or request came in between. */
		var overtaken = false
		val result get() = when {
			overtaken -> StreamRefresh.NONE
			done.getCompleted() -> StreamRefresh.REPLACED
			keepOld -> StreamRefresh.KEPT
			else -> StreamRefresh.NONE
		}
	}

	val refreshes = mutableListOf<Refresh>()

	private val streamCollected = CompletableDeferred<Unit>()

	/** [currentStream] as the services see it. Tells when a collector is done with the first value and waits for the next. */
	@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
	private val collectedStream = object : StateFlow<PlayableMediaStream?> by currentStream {
		override suspend fun collect(collector: FlowCollector<PlayableMediaStream?>): Nothing = currentStream.collect { stream ->
			collector.emit(stream)
			streamCollected.complete(Unit)
		}
	}

	val mediaStreamService = mockk<MediaStreamService> {
		every { currentStream } returns collectedStream
		coEvery { refreshStream(any(), any(), any()) } coAnswers {
			Refresh(firstArg(), secondArg(), thirdArg()).also(refreshes::add).run {
				done.await()
				result
			}
		}
	}
	val queue = mockk<QueueService> {
		every { entry } returns this@TestPlayer.entry
		coEvery { peekNext(any<Boolean>(), any<Boolean>()) } answers { next }
		coEvery { next(any<Boolean>(), any<Boolean>()) } answers { skips++; null }
	}
	val state = mockk<PlayerState>(relaxed = true) {
		every { backendEvents } returns events
		every { positionInfo } answers { position }
	}
	val manager = mockk<PlaybackManager> {
		every { backend } returns this@TestPlayer.backend
		every { state } returns this@TestPlayer.state
		every { getService(QueueService::class) } returns queue
		every { getService(MediaStreamService::class) } returns mediaStreamService
		every { getService(StartDelayService::class) } answers { startDelay }
	}

	/** Start [service] like the playback manager does, the function is internal to the core module. */
	fun <T : PlayerService> start(service: T): T {
		PlayerService::class.java.methods.single { it.name.startsWith("initialize") }
			.invoke(service, manager, state, job + Dispatchers.Unconfined)
		return service
	}

	suspend fun awaitEventCollector() = events.subscriptionCount.first { it > 0 }
	suspend fun awaitStreamCollector() = streamCollected.await()

	/** Make [stream] the one that plays. */
	fun play(stream: PlayableMediaStream) {
		stream.queueEntry.mediaStream = stream
		entry.value = stream.queueEntry
		currentStream.value = stream
	}

	fun error(stream: PlayableMediaStream, position: Duration = 5.minutes) {
		events.tryEmit(PlayerBackendEvent.PlayStateChanged(PlayState.ERROR, stream, position))
	}
}

internal fun videoEntry(
	type: BaseItemKind = BaseItemKind.MOVIE,
	options: StreamOptions? = StreamOptions(),
	mediaType: MediaType = MediaType.VIDEO,
	id: UUID = UUID.randomUUID(),
	userData: UserItemDataDto? = null,
) = QueueEntry().also {
	it.baseItem = BaseItemDto(id = id, type = type, mediaType = mediaType, userData = userData)
	if (options != null) it.streamOptions = options
}

internal fun testStream(
	entry: QueueEntry,
	method: MediaConversionMethod = MediaConversionMethod.None,
	identifier: String = "session",
	transcodeReasons: List<String> = emptyList(),
) = PlayableMediaStream(
	identifier = identifier,
	conversionMethod = method,
	container = MediaStreamContainer("mkv"),
	tracks = emptyList(),
	queueEntry = entry,
	url = "https://demo.test/$identifier",
	transcodeReasons = transcodeReasons,
)
