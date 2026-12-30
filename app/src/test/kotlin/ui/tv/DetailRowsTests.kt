package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.ui.itemhandling.AudioState
import org.jellyfin.androidtv.ui.itemhandling.ItemLaunchAction
import org.jellyfin.androidtv.ui.itemhandling.ItemLaunchRules
import org.jellyfin.androidtv.ui.itemhandling.LaunchContext
import org.jellyfin.androidtv.ui.tv.browse.BrowseContent
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowQuery
import org.jellyfin.androidtv.ui.tv.browse.rowItem
import org.jellyfin.androidtv.ui.tv.details.DetailRowSettings
import org.jellyfin.androidtv.ui.tv.details.DetailRows
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.BaseItemPerson
import org.jellyfin.sdk.model.api.ChapterInfo
import org.jellyfin.sdk.model.api.PersonKind
import java.time.LocalDateTime
import java.util.UUID

private fun person(name: String, kind: PersonKind) = BaseItemPerson(id = UUID.randomUUID(), name = name, type = kind)
private fun chapter(ticks: Long) = ChapterInfo(startPositionTicks = ticks, name = "$ticks", imageDateModified = LocalDateTime.MIN)

class DetailRowsTests : FunSpec({
	val settings = DetailRowSettings()
	val people = listOf(person("a", PersonKind.ACTOR), person("g", PersonKind.GUEST_STAR))
	fun keys(item: BaseItemDto, with: DetailRowSettings = settings) = DetailRows.of(item, with).map { it.key }

	test("a film shows only the rows that have something") {
		val movie = detailItem(BaseItemKind.MOVIE)
		keys(movie) shouldContainExactly listOf("similar")
		val full = movie.copy(
			partCount = 2, people = people, specialFeatureCount = 1, localTrailerCount = 2, chapters = listOf(chapter(0)),
		)
		keys(full) shouldContainExactly listOf("parts", "cast", "specials", "trailers", "chapters", "similar")
		// One trailer has its button
		keys(movie.copy(localTrailerCount = 1)) shouldContainExactly listOf("similar")
	}

	test("marking a card as watched does not load the similar titles again") {
		DetailRows.of(detailItem(BaseItemKind.MOVIE), settings).single { it.key == "similar" }.triggers shouldBe emptySet()
	}

	test("OK plays a trailer, everything else opens its page") {
		val movie = detailItem(BaseItemKind.MOVIE).copy(localTrailerCount = 2, partCount = 2)
		val rows = DetailRows.of(movie, settings).associateBy { it.key }
		fun ok(row: String, item: BaseItemDto) =
			ItemLaunchRules.decide(BrowseContent.Item(item).rowItem(rows.getValue(row).cards), LaunchContext(), AudioState())

		val trailer = detailItem(BaseItemKind.TRAILER)
		ok("trailers", trailer) shouldBe ItemLaunchAction.Play(trailer, allowIntros = false)
		ok("similar", movie) shouldBe ItemLaunchAction.Details(movie.id)
		ok("parts", movie) shouldBe ItemLaunchAction.Details(movie.id)
	}

	test("the settings hide cast and chapters and size the pictures of people") {
		val movie = detailItem(BaseItemKind.MOVIE).copy(people = people, chapters = listOf(chapter(0)))
		keys(movie, settings.copy(cast = false, chapters = false)) shouldContainExactly listOf("similar")
		DetailRows.of(movie, settings.copy(castSize = 170)).first().cards.height shouldBe 170
	}

	test("round people are as wide as their upright pictures, and only they are round") {
		val movie = detailItem(BaseItemKind.MOVIE).copy(people = people, chapters = listOf(chapter(0)))
		DetailRows.of(movie, settings).none { it.cards.round } shouldBe true
		val rows = DetailRows.of(movie, settings.copy(castRound = true)).associateBy { it.key }
		rows.getValue("cast").cards.height shouldBe 101
		rows.filterValues { it.cards.round }.keys shouldBe setOf("cast")
	}

	test("the settings size the chapters and the similar titles, each on its own") {
		val movie = detailItem(BaseItemKind.MOVIE).copy(chapters = listOf(chapter(0)))
		val heights = DetailRows.of(movie, settings.copy(chapterSize = 155, similarSize = 230)).associate { it.key to it.cards.height }
		heights shouldBe mapOf("chapters" to 155, "similar" to 230)
	}

	test("the rows of a series in their order") {
		keys(detailItem(BaseItemKind.SERIES).copy(people = people, specialFeatureCount = 1)) shouldContainExactly
			listOf("specials", "upcoming", "cast", "similar")
		DetailRows.of(detailItem(BaseItemKind.SERIES), settings).last().query.queryType shouldBe QueryType.SimilarSeries
	}

	test("every season has a row of its own, the specials last") {
		val series = detailItem(BaseItemKind.SERIES)
		val (specials, first, second) = listOf(0, 1, 2).map { detailItem(BaseItemKind.SEASON, "S$it").copy(indexNumber = it) }
		val rows = DetailRows.of(series, settings, listOf(specials, first, second))
		rows.map { it.key } shouldContainExactly listOf(first, second, specials).map { "season:${it.id}" } + listOf("upcoming", "similar")
		val request = (rows.first().query as BrowseRowQuery.Episodes).request
		request.seriesId shouldBe series.id
		request.seasonId shouldBe first.id
	}

	test("an episode shows what follows and its guest stars only") {
		val rows = DetailRows.of(detailItem(BaseItemKind.EPISODE).copy(seriesId = UUID.randomUUID(), seasonId = UUID.randomUUID(), people = people), settings)
		rows.map { it.key } shouldContainExactly listOf("next", "guests")
		(rows.last().query as BrowseRowQuery.People).people.map { it.name } shouldContainExactly listOf("g")
	}

	test("people, artists and everything else") {
		keys(detailItem(BaseItemKind.PERSON)) shouldContainExactly listOf("movies", "series", "episodes")
		keys(detailItem(BaseItemKind.MUSIC_ARTIST)) shouldContainExactly listOf("albums")
		keys(detailItem(BaseItemKind.TRAILER)) shouldContainExactly listOf("similar")
		keys(detailItem(BaseItemKind.SEASON)).shouldBeEmpty()
	}

	test("an unchanged title has equal rows, so nothing loads again") {
		val movie = detailItem(BaseItemKind.MOVIE).copy(people = people)
		DetailRows.of(movie, settings) shouldBe DetailRows.of(movie.copy(userData = detailUserData(minutes = 3)), settings)
	}

	test("cast and chapters came with the title and are not asked for") {
		val movie = detailItem(BaseItemKind.MOVIE).copy(people = people, chapters = listOf(chapter(0), chapter(5)))
		val rows = DetailRows.of(movie, settings)
		rows.first { it.key == "cast" }.query.known?.map { (it as BrowseContent.Person).person.name } shouldBe listOf("a", "g")
		rows.first { it.key == "chapters" }.query.known?.map { it.id } shouldBe listOf("chapter-0", "chapter-5")
	}

	test("what follows an episode is asked for from there on, not the whole season") {
		val episode = detailItem(BaseItemKind.EPISODE).copy(seriesId = UUID.randomUUID(), seasonId = UUID.randomUUID())
		val request = (DetailRows.of(episode, settings).first { it.key == "next" }.query as BrowseRowQuery.Following).request
		request.seriesId shouldBe episode.seriesId
		request.seasonId shouldBe episode.seasonId
		request.startItemId shouldBe episode.id
		// The episode itself comes along and is left out
		request.limit shouldBe 21
	}
})
