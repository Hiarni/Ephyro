package org.jellyfin.androidtv.ui.playback.rewrite

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.ui.livetv.LiveTvRepository
import org.jellyfin.playback.core.PlayerState
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.mediastream.isLiveChannel
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.plugin.PlayerService
import org.jellyfin.playback.core.queue.Queue
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.model.api.BaseItemDto
import timber.log.Timber
import java.time.Clock
import java.time.Instant
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

private const val LIVE_SPEED = 1f

/**
 * Everything the new player does for live TV beside playing the stream. It acts on the channels of the video player only (entries with
 * [isLiveChannel]) and leaves files and music alone:
 *
 * - remembers the last and previous channel in the [LiveTvRepository], which the guide and the channel bar share,
 * - keeps the speed at 1.0, playing faster would only run into the end of the broadcast. The speed set before comes back afterwards,
 * - follows the current [program] and its [progress],
 * - changes the channel within the queue: [channelUp], [channelDown], [previousChannel] and [switchTo].
 */
class LiveTvPlayerService(
	private val loadChannel: suspend (UUID) -> BaseItemDto,
	private val onChannelWatched: (UUID) -> Unit,
	private val previousChannelId: () -> UUID?,
	private val clock: Clock = Clock.systemDefaultZone(),
	private val mainContext: CoroutineContext = Dispatchers.Main,
	private val ioContext: CoroutineContext = Dispatchers.IO,
) : PlayerService() {
	constructor(api: ApiClient, repository: LiveTvRepository) : this(
		loadChannel = { id -> api.liveTvApi.getChannel(id).content },
		onChannelWatched = { id -> repository.watched(id) },
		previousChannelId = { repository.previousChannel },
	)

	private val _program = MutableStateFlow<LiveTvProgram?>(null)

	/** The playing channel with its current program, null while no live channel plays or its first answer is not there yet. */
	val program: StateFlow<LiveTvProgram?> = _program.asStateFlow()

	// Conflated: several requests while one is running are one
	private val programRequests = Channel<Unit>(Channel.CONFLATED)

	// Main thread only
	private var speedBeforeLive: Float? = null
	private var playedStream: PlayableMediaStream? = null
	private var streamStart: Instant? = null

	override suspend fun onInitialize() {
		coroutineScope.launch(mainContext) { follow(manager.queue.entry, state) }
	}

	internal suspend fun follow(entries: StateFlow<QueueEntry?>, player: PlayerState): Unit = coroutineScope {
		launch {
			entries.collect { entry ->
				keepLiveSpeed(entry, player)
				if (entry?.isLiveChannel == true) entry.baseItem?.id?.let(onChannelWatched)
			}
		}
		launch { player.speed.collect { keepLiveSpeed(entries.value, player) } }
		launch { player.backendEvents.collect(::onBackendEvent) }
		// Latest: leaving the channel ends the requests for it
		launch { entries.collectLatest(::followProgram) }
	}

	// Speed

	private fun keepLiveSpeed(entry: QueueEntry?, player: PlayerState) {
		if (entry?.isLiveChannel == true) {
			if (speedBeforeLive == null) speedBeforeLive = player.speed.value
			if (player.speed.value != LIVE_SPEED) player.setSpeed(LIVE_SPEED)
		} else {
			val speed = speedBeforeLive ?: return
			speedBeforeLive = null
			// Playback ended: whatever plays next sets its own, and music none
			if (entry != null && player.speed.value != speed) player.setSpeed(speed)
		}
	}

	// Program

	/** Ask for the program of the playing channel again, e.g. after a recording was set or cancelled. */
	fun refreshProgram() {
		programRequests.trySend(Unit)
	}

	private suspend fun followProgram(entry: QueueEntry?) {
		_program.value = null
		val channelId = entry?.takeIf { it.isLiveChannel }?.baseItem?.id ?: return
		// Left over from the channel before
		programRequests.tryReceive()

		while (true) {
			val program = loadProgram(channelId)
			// After a failure the last known program stays, its times are still right
			if (program != null) _program.value = program

			withTimeoutOrNull(nextProgramCheck(program, clock.instant())) { programRequests.receive() }
		}
	}

	private suspend fun loadProgram(channelId: UUID): LiveTvProgram? = try {
		withContext(ioContext) { loadChannel(channelId) }.toLiveTvProgram(clock.zone)
	} catch (err: CancellationException) {
		throw err
	} catch (@Suppress("TooGenericExceptionCaught") err: Exception) {
		// Only the program data is missing, playback goes on
		Timber.w(err, "Unable to load the program of channel $channelId")
		null
	}

	private fun onBackendEvent(event: PlayerBackendEvent) {
		if (event !is PlayerBackendEvent.PlayStateChanged) return
		val stream = event.stream?.takeIf { it.queueEntry.isLiveChannel }

		when (event.state) {
			PlayState.PLAYING -> if (stream !== playedStream) {
				playedStream = stream
				streamStart = stream
					?.takeIf { it.conversionMethod != MediaConversionMethod.None }
					?.let { clock.instant() - (event.position ?: Duration.ZERO).toJavaDuration() }
			}

			PlayState.STOPPED,
			PlayState.ERROR -> {
				playedStream = null
				streamStart = null
			}

			PlayState.PAUSED -> Unit
		}
	}

	/**
	 * Progress within the current program right now, null without one. Call it on the main thread, for example with each step of the
	 * seek bar. See [progress] for a flow.
	 */
	fun getProgress(): LiveTvProgress? = getProgress(state)

	private fun getProgress(player: PlayerState): LiveTvProgress? {
		val program = _program.value ?: return null
		return liveTvProgress(program, clock.instant(), player.positionInfo.active, streamStart)
	}

	/** [getProgress] every second, only while it is collected and a program is known. */
	val progress: Flow<LiveTvProgress?> get() = progress(state)

	@OptIn(ExperimentalCoroutinesApi::class)
	internal fun progress(player: PlayerState): Flow<LiveTvProgress?> = program.flatMapLatest { program ->
		if (program?.start == null) return@flatMapLatest flowOf<LiveTvProgress?>(null)
		flow<LiveTvProgress?> {
			while (true) {
				emit(getProgress(player))
				delay(1.seconds)
			}
		}
	}.distinctUntilChanged().flowOn(mainContext)

	// Channels

	/** The channel after this one in the list. Returns false, and nothing happens, at the end of the list or without a live channel. */
	suspend fun channelUp(): Boolean = moveBy(manager.queue, 1)

	/** The channel before this one in the list. Returns false, and nothing happens, at its start or without a live channel. */
	suspend fun channelDown(): Boolean = moveBy(manager.queue, -1)

	/** Back to the channel watched before this one, in either player. */
	suspend fun previousChannel(): Boolean = previousChannelId()?.let { switchTo(it) } ?: false

	/**
	 * Change to the channel with [channelId]. Nothing restarts when it already plays. Returns false when no live channel plays or the
	 * queue does not have the channel (the channel list is not loaded yet, or the channel is gone): launch it like a new item then.
	 */
	suspend fun switchTo(channelId: UUID): Boolean = switchTo(manager.queue, channelId)

	internal suspend fun moveBy(queue: Queue, step: Int): Boolean {
		if (queue.entry.value?.isLiveChannel != true) return false
		// By position, not by play history: down is the channel before this one, also after a jump
		val index = queue.entryIndex.value + step
		if (index !in 0 until queue.estimatedSize) return false

		return queue.setIndex(index) != null
	}

	internal suspend fun switchTo(queue: Queue, channelId: UUID): Boolean {
		val entry = queue.entry.value
		if (entry?.isLiveChannel != true) return false
		if (entry.baseItem?.id == channelId) return true

		val channels = queue.getSuppliers().singleOrNull() as? VideoQueueSupplier ?: return false
		val index = channels.items.indexOfFirst { it.id == channelId }
		return index != -1 && queue.setIndex(index) != null
	}
}
