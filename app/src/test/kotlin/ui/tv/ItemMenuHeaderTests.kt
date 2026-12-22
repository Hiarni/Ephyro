package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction
import org.jellyfin.androidtv.ui.tv.menu.ItemMenuHeader
import org.jellyfin.androidtv.ui.tv.menu.ItemMenuHeaders
import org.jellyfin.androidtv.ui.tv.menu.icon
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.NameGuidPair
import java.util.UUID

class ItemMenuHeaderTests : FunSpec({
	val runtime: (Int) -> String = { "$it min" }

	fun item(type: BaseItemKind, name: String? = "Name") = BaseItemDto(id = UUID.randomUUID(), type = type, name = name)

	// Ticks are 100 ns
	fun minutes(value: Long) = value * 600_000_000L

	test("films and videos show year and runtime, each only when known") {
		val film = item(BaseItemKind.MOVIE).copy(productionYear = 1999, runTimeTicks = minutes(136))
		ItemMenuHeaders.of(film, "fallback", runtime) shouldBe ItemMenuHeader("Name", "1999 · 136 min")
		ItemMenuHeaders.subtitle(film.copy(runTimeTicks = null), runtime) shouldBe "1999"
		ItemMenuHeaders.subtitle(film.copy(productionYear = null), runtime) shouldBe "136 min"
		// Less than a minute is no runtime
		ItemMenuHeaders.subtitle(film.copy(productionYear = null, runTimeTicks = 1000L), runtime) shouldBe null
	}

	test("episodes show series and number, seasons their series") {
		val episode = item(BaseItemKind.EPISODE, "Pilot").copy(seriesName = "Serie", parentIndexNumber = 1, indexNumber = 3)
		ItemMenuHeaders.of(episode, "fallback", runtime) shouldBe ItemMenuHeader("Pilot", "Serie · S1:E3")
		ItemMenuHeaders.subtitle(episode.copy(indexNumber = null), runtime) shouldBe "Serie"
		ItemMenuHeaders.subtitle(item(BaseItemKind.SEASON).copy(seriesName = "Serie"), runtime) shouldBe "Serie"
	}

	test("a track shows its own artists as its card does, then the album artists") {
		// A sampler: the album artist is no help
		val track = item(BaseItemKind.AUDIO).copy(albumArtist = "Various Artists", artists = listOf("Sänger"))
		ItemMenuHeaders.subtitle(track, runtime) shouldBe "Sänger"
		ItemMenuHeaders.subtitle(track.copy(artists = listOf("A", "B")), runtime) shouldBe "A, B"
		ItemMenuHeaders.subtitle(track.copy(artists = emptyList(), albumArtists = listOf(NameGuidPair("Band", UUID.randomUUID()))), runtime) shouldBe "Band"
		ItemMenuHeaders.subtitle(track.copy(artists = null), runtime) shouldBe "Various Artists"
	}

	test("an album shows its album artist, then its artists") {
		val album = item(BaseItemKind.MUSIC_ALBUM).copy(albumArtist = "Band", artists = listOf("Sänger"))
		ItemMenuHeaders.subtitle(album, runtime) shouldBe "Band"
		ItemMenuHeaders.subtitle(album.copy(albumArtist = null), runtime) shouldBe "Sänger"
		ItemMenuHeaders.subtitle(item(BaseItemKind.MUSIC_ARTIST), runtime) shouldBe null
	}

	test("programs show episode title and channel") {
		val program = item(BaseItemKind.PROGRAM).copy(episodeTitle = "Folge", channelName = "Sender")
		ItemMenuHeaders.subtitle(program, runtime) shouldBe "Folge · Sender"
	}

	test("without a name the fallback title is shown, without an item no subtitle") {
		ItemMenuHeaders.of(item(BaseItemKind.MOVIE, name = " "), "Karte", runtime).title shouldBe "Karte"
		ItemMenuHeaders.of(null, "Karte", runtime) shouldBe ItemMenuHeader("Karte", null)
	}

	test("every entry has a symbol") {
		ItemMenuAction.entries.forEach { action -> (action.icon() != 0) shouldBe true }
	}
})
