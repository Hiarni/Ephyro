package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.playback.segment.EpisodesInARow
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.extensions.inWholeTicks
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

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
			return row.started(item)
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
