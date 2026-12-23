package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.ui.playback.rewrite.LiveTvPlayerService
import org.jellyfin.androidtv.ui.playback.rewrite.LiveTvProgram
import org.jellyfin.androidtv.ui.playback.rewrite.LiveTvProgress
import org.jellyfin.androidtv.ui.playback.rewrite.VideoQueueSupplier
import org.jellyfin.androidtv.ui.playback.rewrite.liveTvProgress
import org.jellyfin.androidtv.ui.playback.rewrite.liveTvQueueStart
import org.jellyfin.androidtv.ui.playback.rewrite.nextProgramCheck
import org.jellyfin.androidtv.ui.playback.rewrite.toLiveTvProgram
import org.jellyfin.playback.core.PlayerState
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamContainer
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.mediastream.isLiveChannel
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.model.PositionInfo
import org.jellyfin.playback.core.queue.Queue
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

private val zone = ZoneId.of("Europe/Berlin")
private val eight = Instant.parse("2026-12-22T19:00:00Z")

private fun channel(currentProgram: BaseItemDto? = null, id: UUID = UUID.randomUUID()) =
	BaseItemDto(id = id, type = BaseItemKind.TV_CHANNEL, currentProgram = currentProgram)

/** A program from 20:00 in local time, as the SDK hands it out. */
private fun program(duration: Duration = 1.hours): BaseItemDto {
	val start = LocalDateTime.ofInstant(eight, zone)
	return BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.PROGRAM, startDate = start, endDate = start + duration.toJavaDuration())
}

private fun entry(item: BaseItemDto) = QueueEntry().also {
	it.baseItem = item
	it.streamOptions = StreamOptions()
	it.isLiveChannel = item.type == BaseItemKind.TV_CHANNEL
}

class LiveTvQueueTests : FunSpec({
	val channels = List(4) { channel() }

	test("a channel starts at its place among all channels and keeps its launched item") {
		val launched = channel(program(), id = channels[2].id)
		val start = liveTvQueueStart(VideoQueueStart(listOf(launched), 0), channels)

		start.startIndex shouldBe 2
		start.items[2] shouldBeSameInstanceAs launched
		start.items.map { it.id } shouldBe channels.map { it.id }
	}

	test("other items and unknown channels start as launched") {
		val movie = VideoQueueStart(listOf(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE)), 0)
		liveTvQueueStart(movie, channels) shouldBeSameInstanceAs movie

		val unknown = VideoQueueStart(listOf(channel()), 0)
		liveTvQueueStart(unknown, channels) shouldBeSameInstanceAs unknown
		liveTvQueueStart(unknown, emptyList()) shouldBeSameInstanceAs unknown
	}

	class Setup(index: Int) {
		val service = LiveTvPlayerService(loadChannel = { error("not used") }, onChannelWatched = {}, previousChannelId = { null })
		val current = MutableStateFlow<QueueEntry?>(entry(channels[index]))
		val queue = mockk<Queue> {
			every { entry } returns current
			every { entryIndex } returns MutableStateFlow(index)
			every { estimatedSize } returns channels.size
			every { getSuppliers() } returns listOf(VideoQueueSupplier(mockk(), channels) { _, _ -> StreamOptions() })
			coEvery { setIndex(any(), any()) } answers { entry(channels[firstArg()]) }
		}
	}

	test("up and down go to the channels next to this one") {
		val setup = Setup(1)
		setup.service.moveBy(setup.queue, 1) shouldBe true
		coVerify(exactly = 1) { setup.queue.setIndex(2, false) }
		setup.service.moveBy(setup.queue, -1) shouldBe true
		coVerify(exactly = 1) { setup.queue.setIndex(0, false) }
	}

	test("nothing happens at either end") {
		val first = Setup(0)
		first.service.moveBy(first.queue, -1) shouldBe false
		val last = Setup(3)
		last.service.moveBy(last.queue, 1) shouldBe false

		for (setup in listOf(first, last)) coVerify(exactly = 0) { setup.queue.setIndex(any(), any()) }
	}

	test("a channel is found by its id, the playing one does not restart and an unknown one is refused") {
		val setup = Setup(1)
		setup.service.switchTo(setup.queue, channels[3].id) shouldBe true
		coVerify(exactly = 1) { setup.queue.setIndex(3, false) }

		setup.service.switchTo(setup.queue, channels[1].id) shouldBe true
		setup.service.switchTo(setup.queue, UUID.randomUUID()) shouldBe false
		coVerify(exactly = 1) { setup.queue.setIndex(any(), any()) }
	}

	test("nothing switches after a stop or while a film plays") {
		val setup = Setup(1)
		for (current in listOf(null, entry(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE)))) {
			setup.current.value = current
			setup.service.moveBy(setup.queue, 1) shouldBe false
			setup.service.switchTo(setup.queue, channels[3].id) shouldBe false
		}
		coVerify(exactly = 0) { setup.queue.setIndex(any(), any()) }
	}
})

class LiveTvProgressTests : FunSpec({
	val info = channel(program()).toLiveTvProgram(zone)

	test("program times are local times") {
		info.start shouldBe eight
		info.end shouldBe eight.plusSeconds(3600)
	}

	test("a direct channel is live") {
		liveTvProgress(info, eight.plusSeconds(900), position = 5.seconds, streamStart = null) shouldBe
			LiveTvProgress(live = 15.minutes, playback = 15.minutes, duration = 1.hours)
	}

	test("a paused server stream falls behind the broadcast") {
		// Opened at 20:10, 5 minutes played, now 20:20
		val progress = liveTvProgress(info, eight.plusSeconds(1200), position = 5.minutes, streamStart = eight.plusSeconds(600))!!

		progress.live shouldBe 20.minutes
		progress.playback shouldBe 15.minutes
		progress.behindLive shouldBe 5.minutes
		progress.playbackFraction shouldBe 0.25f
	}

	test("the picture is never ahead of the broadcast nor before the program") {
		liveTvProgress(info, eight.plusSeconds(60), 2.minutes, eight)!!.playback shouldBe 1.minutes
		liveTvProgress(info, eight.plusSeconds(60), 1.minutes, eight.minusSeconds(600))!!.playback shouldBe Duration.ZERO
	}

	test("a program that runs over stays full, without a program there is no progress") {
		liveTvProgress(info, eight.plusSeconds(4000), Duration.ZERO, null)!!.liveFraction shouldBe 1f
		liveTvProgress(channel().toLiveTvProgram(zone), eight, Duration.ZERO, null).shouldBeNull()
	}

	test("the next check comes after the end of the program, but at most once a minute") {
		nextProgramCheck(info, eight.plusSeconds(1800)) shouldBe 30.minutes + 5.seconds
		nextProgramCheck(info, eight.plusSeconds(3599)) shouldBe 1.minutes
		nextProgramCheck(info, eight.plusSeconds(9000)) shouldBe 1.minutes
		nextProgramCheck(channel().toLiveTvProgram(zone), eight) shouldBe 5.minutes
		nextProgramCheck(null, eight) shouldBe 1.minutes
	}
})

@OptIn(ExperimentalCoroutinesApi::class)
class LiveTvPlayerServiceTests : FunSpec({
	class Setup(private val scope: TestScope, speed: Float = 1f) {
		val watched = mutableListOf<UUID>()
		val requests = mutableListOf<UUID>()
		var answer: (UUID) -> BaseItemDto = { id -> channel(program(), id) }
		val entries = MutableStateFlow<QueueEntry?>(null)
		val speed = MutableStateFlow(speed)
		val events = MutableSharedFlow<PlayerBackendEvent>(extraBufferCapacity = 16)
		var position = Duration.ZERO
		val player = mockk<PlayerState>(relaxed = true) {
			every { this@mockk.speed } returns this@Setup.speed
			every { setSpeed(any()) } answers { this@Setup.speed.value = firstArg() }
			every { backendEvents } returns events
			every { positionInfo } answers { PositionInfo(position, position, Duration.ZERO) }
		}
		private val testClock = object : Clock() {
			override fun getZone(): ZoneId = org.jellyfin.androidtv.ui.playback.zone
			override fun withZone(zone: ZoneId): Clock = this
			override fun instant(): Instant = eight.plusMillis(scope.testScheduler.currentTime)
		}
		val service = LiveTvPlayerService(
			loadChannel = { id ->
				requests += id
				answer(id)
			},
			onChannelWatched = { watched += it },
			previousChannelId = { null },
			clock = testClock,
			mainContext = EmptyCoroutineContext,
			ioContext = EmptyCoroutineContext,
		)

		init {
			scope.backgroundScope.launch { service.follow(entries, player) }
			scope.runCurrent()
		}

		fun play(entry: QueueEntry?) {
			entries.value = entry
			scope.runCurrent()
		}

		fun playing(entry: QueueEntry, method: MediaConversionMethod) {
			val stream = PlayableMediaStream("session", method, MediaStreamContainer("ts"), emptyList(), entry, "")
			events.tryEmit(PlayerBackendEvent.PlayStateChanged(PlayState.PLAYING, stream, position)) shouldBe true
			scope.runCurrent()
		}
	}

	test("each watched channel is remembered, films are not") {
		runTest {
			val setup = Setup(this)
			val a = channel()
			val b = channel()
			setup.play(entry(a))
			setup.play(entry(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE)))
			setup.play(entry(b))

			setup.watched shouldContainExactly listOf(a.id, b.id)
		}
	}

	test("live stays at normal speed, the chosen speed comes back afterwards") {
		runTest {
			val setup = Setup(this, speed = 1.5f)
			setup.play(entry(channel()))
			setup.speed.value shouldBe 1f

			// Set from outside, e.g. the media session
			setup.speed.value = 2f
			runCurrent()
			setup.speed.value shouldBe 1f

			setup.play(entry(channel()))
			setup.speed.value shouldBe 1f

			setup.play(entry(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE)))
			setup.speed.value shouldBe 1.5f
		}
	}

	test("after live TV the speed of a film before it is not left to music") {
		runTest {
			val setup = Setup(this, speed = 1.5f)
			setup.play(entry(channel()))
			setup.play(null)
			setup.speed.value shouldBe 1f
		}
	}

	test("the speed of films is left alone") {
		runTest {
			val setup = Setup(this, speed = 1.5f)
			setup.play(entry(BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE)))
			setup.play(null)
			setup.speed.value shouldBe 1.5f
		}
	}

	test("the program is asked for once and again after it ended, and never after the channel stopped") {
		runTest {
			val setup = Setup(this)
			val a = channel()
			setup.play(entry(a))
			setup.requests shouldBe listOf(a.id)
			setup.service.program.value?.channel?.id shouldBe a.id

			advanceTimeBy(59.minutes)
			setup.requests.size shouldBe 1
			advanceTimeBy(2.minutes)
			setup.requests.size shouldBe 2

			setup.play(null)
			setup.service.program.value.shouldBeNull()
			val asked = setup.requests.size
			advanceTimeBy(5.hours)
			setup.requests.size shouldBe asked
		}
	}

	test("zapping only follows the newest channel") {
		runTest {
			val setup = Setup(this)
			val a = channel()
			val b = channel()
			setup.play(entry(a))
			setup.play(entry(b))
			setup.service.program.value?.channel?.id shouldBe b.id

			setup.requests.clear()
			setup.service.refreshProgram()
			runCurrent()
			setup.requests shouldBe listOf(b.id)
		}
	}

	test("a failed request keeps the known program and is tried again") {
		runTest {
			val setup = Setup(this)
			setup.play(entry(channel()))
			val known: LiveTvProgram? = setup.service.program.value

			setup.answer = { throw IOException("offline") }
			setup.service.refreshProgram()
			runCurrent()
			setup.requests.size shouldBe 2
			setup.service.program.value shouldBe known

			advanceTimeBy(61.seconds)
			setup.requests.size shouldBe 3
		}
	}

	test("progress falls behind while a server stream is paused and ends with the channel") {
		runTest {
			val setup = Setup(this)
			val seen = mutableListOf<LiveTvProgress?>()
			backgroundScope.launch { setup.service.progress(setup.player).collect(seen::add) }
			val a = entry(channel())
			setup.play(a)
			setup.playing(a, MediaConversionMethod.Transcode)

			setup.position = 60.seconds
			advanceTimeBy(60.seconds)
			runCurrent()
			seen.last() shouldBe LiveTvProgress(live = 1.minutes, playback = 1.minutes, duration = 1.hours)

			// Paused: the position stays
			advanceTimeBy(60.seconds)
			runCurrent()
			seen.last()?.behindLive shouldBe 1.minutes

			setup.play(null)
			seen.last().shouldBeNull()
		}
	}
})
