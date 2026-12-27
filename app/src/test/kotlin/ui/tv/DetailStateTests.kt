package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.tv.details.DetailState
import org.jellyfin.androidtv.ui.tv.details.RECORDING_PADDINGS
import org.jellyfin.androidtv.ui.tv.details.RecordingOptions
import org.jellyfin.androidtv.ui.tv.details.recordingPaddingIndex
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.BaseItemPerson
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import java.time.LocalDateTime
import java.util.UUID

class DetailStateTests : FunSpec({
	val now = LocalDateTime.of(2026, 12, 23, 20, 0)
	val movie = detailItem(BaseItemKind.MOVIE).copy(runTimeTicks = 90 * TICKS_PER_MINUTE)

	test("a film ends after what is left of it") {
		DetailState(movie).endsAt(now) shouldBe now.plusMinutes(90)
		DetailState(movie.copy(userData = detailUserData(minutes = 30))).endsAt(now) shouldBe now.plusMinutes(60)
		// A position behind the end (a shorter version)
		DetailState(movie.copy(userData = detailUserData(minutes = 100))).endsAt(now) shouldBe now
	}

	test("a broadcast ends when it ends, people and titles without a length never") {
		val end = now.plusMinutes(12)
		DetailState(movie.copy(type = BaseItemKind.PROGRAM, endDate = end)).endsAt(now) shouldBe end
		DetailState(movie.copy(type = BaseItemKind.PERSON)).endsAt(now).shouldBeNull()
		DetailState(movie.copy(type = BaseItemKind.MUSIC_ARTIST)).endsAt(now).shouldBeNull()
		DetailState(movie.copy(runTimeTicks = null)).endsAt(now).shouldBeNull()
		DetailState(movie.copy(runTimeTicks = 0)).endsAt(now).shouldBeNull()
	}

	test("a director only where there is one") {
		val director = BaseItemPerson(id = UUID.randomUUID(), name = "Regie", type = PersonKind.DIRECTOR)
		DetailState(movie).director.shouldBeNull()
		DetailState(movie.copy(people = listOf(director))).director shouldBe "Regie"
		DetailState(detailItem(BaseItemKind.SERIES).copy(people = listOf(director), childCount = 3)).run {
			this.director.shouldBeNull()
			seasons shouldBe 3
		}
		// Known by name the specials are none
		DetailState(
			detailItem(BaseItemKind.SERIES).copy(childCount = 3),
			seasonList = listOf(detailItem(BaseItemKind.SEASON).copy(indexNumber = 0), detailItem(BaseItemKind.SEASON).copy(indexNumber = 1)),
		).seasons shouldBe 1
		// The server did not answer for the seasons
		DetailState(detailItem(BaseItemKind.SERIES).copy(childCount = 3), seasonList = emptyList()).seasons shouldBe 3
	}

	test("the logo of the series is not the one of the episode") {
		val episode = detailItem(BaseItemKind.EPISODE).copy(parentLogoItemId = UUID.randomUUID(), parentLogoImageTag = "x")
		DetailState(episode).isLogoOfParent shouldBe true
		DetailState(movie.copy(imageTags = mapOf(ImageType.LOGO to "x"))).isLogoOfParent shouldBe false
	}

	test("the header describes the chosen version") {
		val a = detailSource("a")
		val b = detailSource("b")
		val state = DetailState(movie.copy(mediaSources = listOf(a, b)))
		state.mediaSource shouldBe a
		// The server puts the chosen version first in its own answer
		state.copy(item = movie.copy(mediaSources = listOf(b, a)), version = 1).mediaSource shouldBe b
		DetailState(movie).mediaSource.shouldBeNull()
	}

	test("the offered padding for any value of the server") {
		recordingPaddingIndex(null) shouldBe 0
		recordingPaddingIndex(-5) shouldBe 0
		recordingPaddingIndex(0) shouldBe 0
		recordingPaddingIndex(299) shouldBe 1
		recordingPaddingIndex(300) shouldBe 2
		recordingPaddingIndex(99_999) shouldBe RECORDING_PADDINGS.lastIndex
	}

	test("saved options change nothing else of the recording") {
		val timer = SeriesTimerInfoDto(id = "s", name = "Serie", prePaddingSeconds = 45, recordNewOnly = true)
		val options = RecordingOptions.of(timer)
		options.prePadding shouldBe 45
		options.applyTo(timer) shouldBe timer.copy(postPaddingSeconds = 0, recordAnyChannel = false, recordAnyTime = false)
	}
})
