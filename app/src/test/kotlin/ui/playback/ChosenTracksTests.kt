package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.types.shouldBeSameInstanceAs
import java.time.Instant
import java.util.UUID

class ChosenTracksTests : FunSpec({
	class Setup {
		var lastPlayback: Instant? = Instant.ofEpochSecond(1)
		val tracks = ChosenTracks { lastPlayback }
		val choice = TrackChoice(UUID.randomUUID(), source = null, subtitle = 2).also(tracks::choose)

		fun played() {
			lastPlayback = Instant.ofEpochSecond(2)
		}
	}

	test("a choice counts for one playback, however it was started") {
		val setup = Setup()
		setup.tracks.current shouldBeSameInstanceAs setup.choice
		setup.tracks.onLeft()
		setup.played()
		setup.tracks.current.shouldBeNull()
		// Leaving again does not bring it back
		setup.tracks.onLeft()
		setup.tracks.current.shouldBeNull()
	}

	test("a choice stays when nothing was played") {
		val setup = Setup()
		setup.tracks.onLeft()
		setup.tracks.current shouldBeSameInstanceAs setup.choice
	}

	test("the same tracks chosen again after the return count, also when the page is left once more") {
		val setup = Setup()
		setup.tracks.onLeft()
		setup.played()
		val again = setup.choice.copy().also(setup.tracks::choose)
		setup.tracks.current shouldBeSameInstanceAs again
		setup.tracks.onLeft()
		setup.tracks.current shouldBeSameInstanceAs again
	}
})
