package org.jellyfin.playback.core.mediastream

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.PlayerState
import org.jellyfin.playback.core.backend.PlayerBackend
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.queue.EntryEndAction
import org.jellyfin.playback.core.queue.EntryEndInterceptor
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.QueueService
import org.jellyfin.playback.core.timedevent.BlockActivation
import org.jellyfin.playback.core.timedevent.TimedEvent
import org.jellyfin.playback.core.timedevent.timedEvents
import java.lang.ref.WeakReference
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Resolves each entry only when the test says so, and records what it is asked to release. */
private class GatedResolver : MediaStreamResolver, MediaStreamReleaser {
	private val answers = mutableMapOf<QueueEntry, ArrayDeque<CompletableDeferred<PlayableMediaStream?>>>()
	val requested = mutableListOf<QueueEntry>()
	val released = mutableListOf<Pair<PlayableMediaStream, MediaStreamReleaseReason>>()

	private fun pending(entry: QueueEntry) = answers.getOrPut(entry) { ArrayDeque() }

	override suspend fun getStream(queueEntry: QueueEntry): PlayableMediaStream? {
		requested += queueEntry
		val answer = CompletableDeferred<PlayableMediaStream?>()
		pending(queueEntry).addLast(answer)
		return answer.await()
	}

	/** Answer the oldest open request for [entry]. */
	fun answer(entry: QueueEntry, stream: PlayableMediaStream?) {
		pending(entry).removeFirst().complete(stream)
	}

	/** Let the oldest open request for [entry] fail. */
	fun fail(entry: QueueEntry, error: Throwable) {
		pending(entry).removeFirst().completeExceptionally(error)
	}

	/** Answer the newest open request for [entry]. */
	fun answerNewest(entry: QueueEntry, stream: PlayableMediaStream?) {
		pending(entry).removeLast().complete(stream)
	}

	override suspend fun releaseStream(stream: PlayableMediaStream, reason: MediaStreamReleaseReason) {
		released += stream to reason
	}
}

private fun stream(
	entry: QueueEntry,
	liveStreamId: String? = null,
	method: MediaConversionMethod = MediaConversionMethod.None,
) = PlayableMediaStream(
	identifier = "session",
	conversionMethod = method,
	container = MediaStreamContainer("mkv"),
	tracks = emptyList(),
	queueEntry = entry,
	url = "https://demo.test/${entry.hashCode()}",
	liveStreamId = liveStreamId,
)

/** Takes over the failures of [handled] and records them. */
private class RecordingFailureHandler(private val handled: QueueEntry) : MediaStreamFailureHandler() {
	val failures = mutableListOf<Pair<QueueEntry, Throwable?>>()

	override fun handlesFailure(entry: QueueEntry) = entry === handled
	override suspend fun onStreamFailure(entry: QueueEntry, error: Throwable?) {
		failures += entry to error
	}
}

/** Reports a stop only when the test says so. */
private class GatedStopReporter : MediaStreamStopReporter() {
	val awaited = mutableListOf<PlayableMediaStream>()
	val reported = CompletableDeferred<Unit>()

	override suspend fun awaitStopReported(stream: PlayableMediaStream) {
		awaited += stream
		reported.await()
	}
}

private class Player(
	private val job: Job,
	preloadDuration: Duration = Duration.ZERO,
	entryEndInterceptor: EntryEndInterceptor? = null,
) {
	var stopReporter: MediaStreamStopReporter? = null
	val playState = MutableStateFlow(PlayState.PLAYING)
	private val state = mockk<PlayerState>(relaxed = true) { every { playState } returns this@Player.playState }
	var failureHandler: MediaStreamFailureHandler? = null
	val entries = MutableStateFlow<QueueEntry?>(null)
	var next: QueueEntry? = null
	val backend = mockk<PlayerBackend>(relaxed = true)
	val resolver = GatedResolver()
	val queue = mockk<QueueService> {
		every { entry } returns this@Player.entries
		coEvery { peekNext(any<Boolean>(), any<Boolean>()) } answers { this@Player.next }
	}
	val manager = mockk<PlaybackManager> {
		every { backend } returns this@Player.backend
		every { getService(QueueService::class) } returns queue
		every { getService(MediaStreamFailureHandler::class) } answers { failureHandler }
		every { getService(MediaStreamStopReporter::class) } answers { stopReporter }
	}

	// Unconfined runs the main thread work right away, so each step is done when the call that triggers it returns
	val service = MediaStreamService(
		listOf(resolver), preloadDuration, Dispatchers.Unconfined, Dispatchers.Unconfined, entryEndInterceptor,
	).apply {
		initialize(this@Player.manager, this@Player.state, job)
	}

	suspend fun started() {
		entries.subscriptionCount.first { it > 0 }
		// The first (empty) entry stops the backend
		verify(timeout = 5_000) { backend.stop() }
		// The thread that started the service is still busy with that entry for a moment: it would take the next one as well, at a time
		// of its own. Once it is done, only the job that watches the queue is left
		withTimeout(5.seconds) { while (job.children.count() > 1) delay(1) }
	}

	/** Reach the preload point of [entry], the current one, with [next] after it. */
	fun preloadFrom(entry: QueueEntry, next: QueueEntry) {
		this.next = next
		val preload = entry.timedEvents.orEmpty().filterIsInstance<TimedEvent.Block>().single()
		requireNotNull(preload.onActivate).invoke(BlockActivation.Natural(Duration.ZERO))
	}
}

/** Play a live stream on a new entry and leave it, returns a weak reference to that stream. */
private fun Player.playLiveAndLeave(): WeakReference<PlayableMediaStream> {
	val channel = QueueEntry()
	val live = stream(channel, liveStreamId = "live-a")
	channel.mediaStream = live
	entries.value = channel
	// Handed over, so spent; matching on the entry itself would keep it in the mock
	verify(exactly = 1) { backend.playItem(any()) }
	entries.value = null
	return WeakReference(live)
}

class MediaStreamServiceTests : FunSpec({
	lateinit var job: Job

	beforeTest { job = Job() }
	afterTest { job.cancel() }

	test("the stream of the current entry is handed to the backend") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()

		player.entries.value = a
		val streamA = stream(a)
		player.resolver.answer(a, streamA)

		verify(exactly = 1) { player.backend.playItem(a) }
		a.mediaStream shouldBeSameInstanceAs streamA
	}

	test("a late answer for an entry that is no longer current does not play, the newest one does") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()
		val b = QueueEntry()

		player.entries.value = a
		player.entries.value = b
		val streamB = stream(b)
		player.resolver.answer(b, streamB)
		val streamA = stream(a)
		player.resolver.answer(a, streamA)

		verify(exactly = 1) { player.backend.playItem(b) }
		verify(exactly = 0) { player.backend.playItem(a) }
		// Kept like a preload, so playing it later needs no new request
		a.mediaStream shouldBeSameInstanceAs streamA
		player.resolver.released.shouldBeEmpty()
	}

	test("a late answer with a live stream is closed instead of kept") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()
		val b = QueueEntry()

		player.entries.value = a
		player.entries.value = b
		val liveA = stream(a, liveStreamId = "live-a")
		player.resolver.answer(a, liveA)

		verify(exactly = 0) { player.backend.playItem(a) }
		a.mediaStream.shouldBeNull()
		player.resolver.released shouldBe listOf(liveA to MediaStreamReleaseReason.STALE)
	}

	test("a stop while resolving drops the answer") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()

		player.entries.value = a
		player.entries.value = null
		player.resolver.answer(a, stream(a, liveStreamId = "live-a"))

		verify(exactly = 0) { player.backend.playItem(any()) }
		verify(exactly = 2) { player.backend.stop() }
		player.resolver.released.map { it.second } shouldBe listOf(MediaStreamReleaseReason.STALE)
	}

	test("going back to an entry after a quick switch plays only the newest answer") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()
		val b = QueueEntry()

		player.entries.value = a
		player.entries.value = b
		player.entries.value = a
		val newest = stream(a)
		// The first request for a answers late, after the switch back, the newest one last
		player.resolver.answer(a, stream(a))
		player.resolver.answer(b, stream(b))
		player.resolver.answer(a, newest)

		verify(exactly = 0) { player.backend.playItem(b) }
		verify(exactly = 1) { player.backend.playItem(a) }
	}

	test("a known stream plays right away without a request") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()
		val streamA = stream(a)
		a.mediaStream = streamA

		player.entries.value = a

		verify(exactly = 1) { player.backend.playItem(a) }
		player.resolver.requested.shouldBeEmpty()
	}

	test("a left live stream stays on its entry until the backend stopped it, playing the entry again asks for a new one") {
		val player = Player(job).apply { started() }
		val channel = QueueEntry()
		val next = QueueEntry()
		val liveA = stream(channel, liveStreamId = "live-a")
		channel.mediaStream = liveA

		player.entries.value = channel
		verify(exactly = 1) { player.backend.playItem(channel) }

		// The next entry is still resolving, the backend plays the channel: its stop report needs the live stream
		player.entries.value = next
		channel.mediaStream shouldBeSameInstanceAs liveA
		player.entries.value = null
		channel.mediaStream shouldBeSameInstanceAs liveA

		// That stop report closed the live stream on the server: playing the channel again asks for a new one
		player.entries.value = channel
		player.resolver.requested shouldBe listOf(next, channel)
		channel.mediaStream shouldBeSameInstanceAs liveA
		val liveB = stream(channel, liveStreamId = "live-b")
		player.resolver.answer(channel, liveB)

		verify(exactly = 2) { player.backend.playItem(channel) }
		channel.mediaStream shouldBeSameInstanceAs liveB
		player.resolver.released.shouldBeEmpty()
	}

	test("a file stream is played again without a new request") {
		val player = Player(job).apply { started() }
		val movie = QueueEntry()
		val other = QueueEntry()
		val movieStream = stream(movie)
		movie.mediaStream = movieStream

		player.entries.value = movie
		player.entries.value = other
		player.entries.value = movie

		verify(exactly = 2) { player.backend.playItem(movie) }
		player.resolver.requested shouldBe listOf(other)
		movie.mediaStream shouldBeSameInstanceAs movieStream
	}

	test("an entry without a stream and nothing after it stops the backend") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()

		player.entries.value = a
		player.resolver.answer(a, null)

		verify(exactly = 0) { player.backend.playItem(any()) }
		verify(exactly = 2) { player.backend.stop() }
	}

	test("a failure handler takes over: the backend stops, nothing is skipped, the error arrives") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()
		val handler = RecordingFailureHandler(a)
		player.failureHandler = handler
		player.next = QueueEntry()
		val error = IllegalStateException("no")

		player.entries.value = a
		player.resolver.fail(a, error)

		handler.failures.map { it.first } shouldBe listOf(a)
		handler.failures.single().second?.message shouldBe "no"
		coVerify(exactly = 0) { player.queue.next(any(), any()) }
		verify(exactly = 2) { player.backend.stop() }
	}

	test("entries the failure handler does not take are still skipped") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()
		val handler = RecordingFailureHandler(QueueEntry())
		player.failureHandler = handler
		player.next = QueueEntry()
		coEvery { player.queue.next(any(), any()) } returns null

		player.entries.value = a
		player.resolver.answer(a, null)

		handler.failures.shouldBeEmpty()
		coVerify(exactly = 1) { player.queue.next(usePlaybackOrder = true, useRepeatMode = false) }
	}

	test("with the server gone only two entries are skipped, play asks for the one it stopped at again") {
		val player = Player(job).apply { started() }
		val queue = List(10) { QueueEntry() }
		player.next = queue.last()
		var index = 0
		coEvery { player.queue.next(any(), any()) } answers { queue[++index].also { player.entries.value = it } }
		player.entries.value = queue[0]
		repeat(3) { player.resolver.answer(queue[it], null) }

		player.entries.value shouldBe queue[2]
		player.resolver.requested shouldBe queue.take(3)

		player.service.onPlay()
		val stream = stream(queue[2])
		player.resolver.answer(queue[2], stream)
		verify(exactly = 1) { player.backend.playItem(queue[2]) }
		player.service.currentStream.value shouldBe stream

		// Nothing to ask for again: it plays
		player.service.onPlay()
		player.resolver.requested.size shouldBe 4
	}

	test("a late failure of an entry that is no longer current is not reported") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()
		val b = QueueEntry()
		val handler = RecordingFailureHandler(a)
		player.failureHandler = handler

		player.entries.value = a
		player.entries.value = b
		player.resolver.fail(a, IllegalStateException("late"))

		handler.failures.shouldBeEmpty()
		verify(exactly = 1) { player.backend.stop() }
	}

	test("a failed refresh stops the backend and goes to the handler") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()
		val handler = RecordingFailureHandler(a)
		player.failureHandler = handler
		a.mediaStream = stream(a)
		player.entries.value = a

		val refresh = CoroutineScope(Dispatchers.Unconfined).async { player.service.refreshStream(a) }
		player.resolver.answer(a, null)

		refresh.await() shouldBe StreamRefresh.NONE
		handler.failures shouldBe listOf(a to null)
		player.service.currentStream.value.shouldBeNull()
	}

	test("a refresh that may keep the old stream plays on when there is no new one") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()
		val handler = RecordingFailureHandler(a)
		player.failureHandler = handler
		val old = stream(a)
		a.mediaStream = old
		player.entries.value = a

		val refresh = CoroutineScope(Dispatchers.Unconfined).async { player.service.refreshStream(a, keepOld = true) }
		player.resolver.answer(a, null)

		refresh.await() shouldBe StreamRefresh.KEPT
		handler.failures.shouldBeEmpty()
		// Only for the empty queue at the start
		verify(exactly = 1) { player.backend.stop() }
		player.service.currentStream.value shouldBeSameInstanceAs old
	}

	test("a refresh that may keep the old stream fails when that one failed meanwhile") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()
		val handler = RecordingFailureHandler(a)
		player.failureHandler = handler
		a.mediaStream = stream(a)
		player.entries.value = a

		val refresh = CoroutineScope(Dispatchers.Unconfined).async { player.service.refreshStream(a, keepOld = true) }
		player.playState.value = PlayState.ERROR
		player.resolver.answer(a, null)

		refresh.await() shouldBe StreamRefresh.NONE
		handler.failures.size shouldBe 1
	}

	test("a refresh seeks to the position asked for when the new stream takes over") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()
		a.mediaStream = stream(a)
		player.entries.value = a
		var position = 10.seconds

		val refresh = CoroutineScope(Dispatchers.Unconfined).async { player.service.refreshStream(a) { position } }
		position = 20.seconds
		player.resolver.answer(a, stream(a, method = MediaConversionMethod.Transcode))

		refresh.await() shouldBe StreamRefresh.REPLACED
		verifyOrder {
			player.backend.playItem(a)
			player.backend.seekTo(20.seconds)
		}
	}

	test("of two refreshes only the newest plays, the first answer does not touch the played stream") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()
		val old = stream(a)
		a.mediaStream = old
		player.entries.value = a

		val scope = CoroutineScope(Dispatchers.Unconfined)
		val first = scope.async { player.service.refreshStream(a) }
		val second = scope.async { player.service.refreshStream(a) }
		player.resolver.answer(a, stream(a, method = MediaConversionMethod.Remux))
		first.await() shouldBe StreamRefresh.NONE
		a.mediaStream shouldBeSameInstanceAs old

		val newest = stream(a, method = MediaConversionMethod.Transcode)
		player.resolver.answer(a, newest)
		second.await() shouldBe StreamRefresh.REPLACED
		a.mediaStream shouldBeSameInstanceAs newest
		player.service.currentStream.value shouldBeSameInstanceAs newest
	}

	test("a refresh that comes too late does not drop the request of the current entry") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()
		val b = QueueEntry()
		a.mediaStream = stream(a)
		player.entries.value = a
		player.entries.value = b

		player.service.refreshStream(a) shouldBe StreamRefresh.NONE
		player.resolver.answer(b, stream(b))

		verify(exactly = 1) { player.backend.playItem(b) }
	}

	test("refreshing releases the old stream first and plays the new one") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()
		val old = stream(a, method = MediaConversionMethod.Transcode)
		a.mediaStream = old
		player.entries.value = a

		val refresh = CoroutineScope(Dispatchers.Unconfined).async { player.service.refreshStream(a) }
		player.resolver.released shouldBe listOf(old to MediaStreamReleaseReason.REFRESH)
		// The backend still plays it until the new one is handed over
		a.mediaStream shouldBeSameInstanceAs old

		val new = stream(a, method = MediaConversionMethod.Transcode)
		player.resolver.answer(a, new)

		refresh.await() shouldBe StreamRefresh.REPLACED
		a.mediaStream shouldBeSameInstanceAs new
		verify(exactly = 2) { player.backend.playItem(a) }
	}

	test("a refresh for an entry that is no longer current plays nothing") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()
		val b = QueueEntry()
		a.mediaStream = stream(a)
		b.mediaStream = stream(b)
		player.entries.value = a

		val refresh = CoroutineScope(Dispatchers.Unconfined).async { player.service.refreshStream(a) }
		player.entries.value = b
		player.resolver.answer(a, stream(a))

		refresh.await() shouldBe StreamRefresh.NONE
		verify(exactly = 1) { player.backend.playItem(a) }
		verify(exactly = 1) { player.backend.playItem(b) }
	}

	test("a stop while refreshing keeps the played stream on the entry, playing the entry again asks for a new one") {
		val player = Player(job).apply { started() }
		val a = QueueEntry()
		val old = stream(a, liveStreamId = "live-a", method = MediaConversionMethod.Transcode)
		a.mediaStream = old
		player.entries.value = a

		val refresh = CoroutineScope(Dispatchers.Unconfined).async { player.service.refreshStream(a) }
		player.entries.value = null
		a.mediaStream shouldBeSameInstanceAs old

		// A late live answer is closed, the old stream stays for the stop report
		player.resolver.answer(a, stream(a, liveStreamId = "live-late"))
		refresh.await() shouldBe StreamRefresh.NONE
		a.mediaStream shouldBeSameInstanceAs old

		player.entries.value = a
		player.resolver.requested shouldBe listOf(a, a)
		val new = stream(a, liveStreamId = "live-b")
		player.resolver.answer(a, new)
		verify(exactly = 2) { player.backend.playItem(a) }
		a.mediaStream shouldBeSameInstanceAs new
	}

	test("a stop with a cleared queue leaves no reference to its streams in the service") {
		val player = Player(job).apply { started() }
		val live = player.playLiveAndLeave()

		// The mock records its calls with the entry, only the service may still hold it
		clearMocks(player.backend, answers = false, recordedCalls = true, childMocks = false, exclusionRules = false)
		repeat(50) {
			if (live.get() == null) return@repeat
			System.gc()
			Thread.sleep(20)
		}

		live.get().shouldBeNull()
	}

	test("the next entry is preloaded with its stream") {
		val player = Player(job, preloadDuration = 15.seconds).apply { started() }
		val a = QueueEntry()
		val b = QueueEntry()
		a.mediaStream = stream(a)
		player.entries.value = a

		player.preloadFrom(a, b)
		val streamB = stream(b)
		player.resolver.answer(b, streamB)

		b.mediaStream shouldBeSameInstanceAs streamB
		verify(exactly = 1) { player.backend.prepareItem(b) }
	}

	test("a live stream is never preloaded, preloading closes it again") {
		val player = Player(job, preloadDuration = 15.seconds).apply { started() }
		val a = QueueEntry()
		val b = QueueEntry()
		a.mediaStream = stream(a)
		player.entries.value = a

		player.preloadFrom(a, b)
		val liveB = stream(b, liveStreamId = "live-b")
		player.resolver.answer(b, liveB)

		b.mediaStream.shouldBeNull()
		player.resolver.released shouldBe listOf(liveB to MediaStreamReleaseReason.STALE)
		verify(exactly = 0) { player.backend.prepareItem(any()) }
	}

	test("nothing is preloaded while a live channel plays") {
		val player = Player(job, preloadDuration = 15.seconds).apply { started() }
		val channel = QueueEntry().apply { isLiveChannel = true }
		channel.mediaStream = stream(channel, liveStreamId = "live")
		player.entries.value = channel

		player.preloadFrom(channel, QueueEntry())

		player.resolver.requested.shouldBeEmpty()
		verify(exactly = 0) { player.backend.prepareItem(any()) }
	}

	test("the next channel is asked for only once the server knows that the one before stopped") {
		val player = Player(job).apply { started() }
		val reporter = GatedStopReporter().also { player.stopReporter = it }
		val a = QueueEntry().apply { isLiveChannel = true }
		val liveA = stream(a, liveStreamId = "live-a").also { a.mediaStream = it }
		player.entries.value = a
		clearMocks(player.backend, answers = false)

		// Two quick switches: only the last one is asked for
		val b = QueueEntry().apply { isLiveChannel = true }
		val c = QueueEntry().apply { isLiveChannel = true }
		player.entries.value = b
		player.entries.value = c
		verify(exactly = 1) { player.backend.stop() }
		reporter.awaited shouldBe listOf(liveA)
		player.resolver.requested.shouldBeEmpty()

		reporter.reported.complete(Unit)
		player.resolver.requested shouldBe listOf(c)
		player.resolver.answer(c, stream(c, liveStreamId = "live-c"))

		verify(exactly = 1) { player.backend.playItem(c) }
		// The stop report closes it, a second one could close it for someone else who watches the channel
		player.resolver.released.shouldBeEmpty()
	}

	test("a channel refused while one switched past still opens is asked for again once that one is closed") {
		val player = Player(job).apply { started() }
		val (b, c, d) = List(3) { QueueEntry().apply { isLiveChannel = true } }

		player.entries.value = b
		player.entries.value = c
		player.resolver.answer(c, null)
		player.resolver.requested shouldBe listOf(b, c)

		// Refused too, although the request before it is already over
		player.entries.value = d
		player.resolver.answer(d, null)
		player.resolver.requested shouldBe listOf(b, c, d)

		val liveB = stream(b, liveStreamId = "live-b")
		player.resolver.answer(b, liveB)
		player.resolver.released shouldBe listOf(liveB to MediaStreamReleaseReason.STALE)
		player.resolver.requested shouldBe listOf(b, c, d, d)
		player.resolver.answer(d, stream(d, liveStreamId = "live-d"))

		verify(exactly = 1) { player.backend.playItem(d) }
		verify(exactly = 0) { player.backend.playItem(c) }
	}

	test("a channel refused with nothing else opening fails right away") {
		val player = Player(job).apply { started() }
		val channel = QueueEntry().apply { isLiveChannel = true }
		val handler = RecordingFailureHandler(channel).also { player.failureHandler = it }

		player.entries.value = channel
		player.resolver.answer(channel, null)

		player.resolver.requested shouldBe listOf(channel)
		handler.failures shouldBe listOf(channel to null)
	}

	listOf(PlayState.ERROR, PlayState.STOPPED).forEach { playState ->
		test("a channel that failed is asked for again only after its stop was reported, in state $playState") {
			val player = Player(job).apply { started() }
			val reporter = GatedStopReporter().also { player.stopReporter = it }
			val channel = QueueEntry().apply { isLiveChannel = true }
			player.entries.value = channel
			player.resolver.answer(channel, stream(channel, liveStreamId = "live"))
			player.playState.value = playState

			val refreshed = CoroutineScope(Dispatchers.Unconfined).async { player.service.refreshStream(channel) }
			player.resolver.requested shouldBe listOf(channel)

			reporter.reported.complete(Unit)
			player.resolver.requested shouldBe listOf(channel, channel)
			player.resolver.answer(channel, stream(channel, liveStreamId = "live-2"))
			refreshed.await() shouldBe StreamRefresh.REPLACED
		}
	}

	test("nothing is preloaded when playback stops after the current entry to ask") {
		val asking = object : EntryEndInterceptor {
			override suspend fun onEntryEnd(entry: QueueEntry) = EntryEndAction.HOLD
			override suspend fun stopsAfter(entry: QueueEntry) = true
		}
		val player = Player(job, preloadDuration = 15.seconds, entryEndInterceptor = asking).apply { started() }
		val a = QueueEntry()
		a.mediaStream = stream(a)
		player.entries.value = a

		player.preloadFrom(a, QueueEntry())

		player.resolver.requested.shouldBeEmpty()
		verify(exactly = 0) { player.backend.prepareItem(any()) }
	}

	test("a live channel without a stream does not skip to the next channel") {
		val player = Player(job).apply { started() }
		val channel = QueueEntry().apply { isLiveChannel = true }
		player.next = QueueEntry()

		player.entries.value = channel
		player.resolver.answer(channel, null)

		coVerify(exactly = 0) { player.queue.next(any(), any()) }
		verify(exactly = 2) { player.backend.stop() }
	}

	test("a preload answer after the entry was handed over does not change its stream") {
		val player = Player(job, preloadDuration = 15.seconds).apply { started() }
		val a = QueueEntry()
		val b = QueueEntry()
		a.mediaStream = stream(a)
		player.entries.value = a
		player.preloadFrom(a, b)

		// The entry becomes current while preloading, its own request answers first
		player.entries.value = b
		val playedB = stream(b, liveStreamId = "live-1")
		player.resolver.answerNewest(b, playedB)
		verify(exactly = 1) { player.backend.playItem(b) }
		val preloadedB = stream(b, liveStreamId = "live-2")
		player.resolver.answer(b, preloadedB)

		b.mediaStream shouldBeSameInstanceAs playedB
		player.resolver.released shouldBe listOf(preloadedB to MediaStreamReleaseReason.STALE)
		verify(exactly = 0) { player.backend.prepareItem(any()) }
	}

	test("a preload answer after a stop is kept like a late answer, the backend prepares nothing") {
		val player = Player(job, preloadDuration = 15.seconds).apply { started() }
		val a = QueueEntry()
		val b = QueueEntry()
		a.mediaStream = stream(a)
		player.entries.value = a
		player.preloadFrom(a, b)

		player.entries.value = null
		val streamB = stream(b)
		player.resolver.answer(b, streamB)

		b.mediaStream shouldBeSameInstanceAs streamB
		player.resolver.released.shouldBeEmpty()
		verify(exactly = 0) { player.backend.prepareItem(any()) }
	}
})
