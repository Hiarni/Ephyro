package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.jellyfin.androidtv.ui.playback.segment.EpisodesInARow
import org.jellyfin.androidtv.ui.playback.segment.EpisodesInARowService
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamContainer
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.extensions.inWholeTicks
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class EpisodesInARowTests : FunSpec({
	val series = UUID.randomUUID()

	fun episode(of: UUID = series) = BaseItemDto(
		id = UUID.randomUUID(), type = BaseItemKind.EPISODE, mediaType = MediaType.VIDEO, seriesId = of, runTimeTicks = 45.minutes.inWholeTicks,
	)

	class Clock {
		var time = 5.hours
		val row = EpisodesInARow { time }

		fun after(wait: Duration, item: BaseItemDto?): Boolean {
			time += wait
			return row.started(item).also { if (item != null) row.playing(item.id) }
		}
	}

	test("the second episode of a series is in a row, and so are all after it") {
		Clock().run {
			after(Duration.ZERO, episode()) shouldBe false
			after(45.minutes, episode()) shouldBe true
			after(45.minutes, episode()) shouldBe true
		}
	}

	test("another series starts over") {
		Clock().run {
			after(Duration.ZERO, episode()) shouldBe false
			after(45.minutes, episode(UUID.randomUUID())) shouldBe false
			after(45.minutes, episode()) shouldBe false
		}
	}

	test("the next evening starts over") {
		Clock().run {
			after(Duration.ZERO, episode()) shouldBe false
			after(20.hours, episode()) shouldBe false
			// A pause to eat is none
			after(1.hours + 40.minutes, episode()) shouldBe true
		}
	}

	test("an episode gone on with the next evening is the first one again") {
		Clock().run {
			val second = episode()
			after(Duration.ZERO, episode()) shouldBe false
			after(45.minutes, second) shouldBe true
			after(20.hours, second) shouldBe false
			after(45.minutes, episode()) shouldBe true
		}
	}

	test("looking for the right episode is not watching") {
		Clock().run {
			after(Duration.ZERO, episode()) shouldBe false
			after(20.seconds, episode()) shouldBe false
			after(45.minutes, episode()) shouldBe true
			after(20.seconds, episode()) shouldBe true
		}
	}

	test("an episode the player never got was not watched: left while it loaded, or missing on the server") {
		Clock().run {
			row.started(episode()) shouldBe false
			after(3.minutes, episode()) shouldBe false
		}
	}

	test("the player may play before the episode was asked for") {
		Clock().run {
			val first = episode()
			row.playing(first.id)
			row.started(first) shouldBe false
			time += 45.minutes
			row.started(episode()) shouldBe true
		}
	}

	test("the time in the menus after the wrong episode is not watching either") {
		Clock().run {
			val wrong = episode()
			after(Duration.ZERO, wrong) shouldBe false
			time += 20.seconds
			row.stopped(wrong.id)
			after(3.minutes, episode()) shouldBe false
		}
	}

	test("a new stream of the same episode goes on counting, e.g. in another quality") {
		Clock().run {
			val first = episode()
			after(Duration.ZERO, first) shouldBe false
			time += 1.minutes
			row.stopped(first.id)
			row.playing(first.id)
			time += 44.minutes
			row.stopped(first.id)
			after(5.minutes, episode()) shouldBe true
		}
	}

	test("only what the player plays counts, not a pause, the search after it or another stream") {
		Clock().run {
			// As the player starts it
			val events = MutableSharedFlow<PlayerBackendEvent>(extraBufferCapacity = 10)
			val scope = CoroutineScope(Dispatchers.Unconfined)
			val service = spyk(EpisodesInARowService(row))
			every { service.state } returns mockk { every { backendEvents } returns events }
			every { service.coroutineScope } returns scope
			Dispatchers.setMain(Dispatchers.Unconfined)
			service.onInitialize()

			fun stream(item: BaseItemDto) = PlayableMediaStream(
				identifier = "stream",
				conversionMethod = MediaConversionMethod.None,
				container = MediaStreamContainer("mkv"),
				tracks = emptyList(),
				queueEntry = QueueEntry().apply { baseItem = item },
				url = "https://example.invalid/stream",
			)
			fun state(item: BaseItemDto, state: PlayState) =
				events.tryEmit(PlayerBackendEvent.PlayStateChanged(state, stream(item), Duration.ZERO))

			val wrong = episode()
			row.started(wrong) shouldBe false
			state(wrong, PlayState.PLAYING)
			time += 20.seconds
			state(wrong, PlayState.PAUSED)
			time += 10.minutes
			state(wrong, PlayState.PLAYING)
			time += 10.seconds
			state(wrong, PlayState.STOPPED)

			val first = episode()
			time += 10.minutes
			row.started(first) shouldBe false
			state(wrong, PlayState.STOPPED)
			state(first, PlayState.PAUSED)
			state(first, PlayState.PLAYING)
			time += 1.minutes
			// Another quality: the old stream goes, the new one starts
			events.tryEmit(PlayerBackendEvent.MediaStreamReplaced(stream(first), 1.minutes))
			state(first, PlayState.PLAYING)
			time += 44.minutes
			events.tryEmit(PlayerBackendEvent.MediaStreamEnded(stream(first), 45.minutes))
			after(5.minutes, episode()) shouldBe true
			scope.cancel()
			Dispatchers.resetMain()
		}
	}

	test("the same episode again gets the same answer, trailers and films do not count") {
		Clock().run {
			val first = episode()
			after(Duration.ZERO, first) shouldBe false
			after(10.minutes, first) shouldBe false
			after(10.minutes, BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.TRAILER, mediaType = MediaType.VIDEO)) shouldBe false
			after(10.minutes, null) shouldBe false
			after(10.minutes, episode()) shouldBe true
		}
	}
})
