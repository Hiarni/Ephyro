package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.tv.details.DetailRowSettings
import org.jellyfin.androidtv.ui.tv.details.DetailRows
import org.jellyfin.androidtv.ui.tv.details.DetailTabs
import org.jellyfin.androidtv.ui.tv.details.EpisodeTexts
import org.jellyfin.androidtv.ui.tv.focus.FocusAnchor
import org.jellyfin.androidtv.ui.tv.focus.FocusMemory
import org.jellyfin.androidtv.ui.tv.focus.ScrollPosition
import org.jellyfin.androidtv.ui.tv.focus.anchorKeys
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.extensions.inWholeTicks
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class DetailTabsTests : FunSpec({
	val series = detailItem(BaseItemKind.SERIES)
	fun season(number: Int, played: Boolean = false) =
		detailItem(BaseItemKind.SEASON, "S$number", userData = detailUserData(played = played)).copy(indexNumber = number)

	fun episode(played: Boolean = false, minutes: Long = 0) = detailItem(BaseItemKind.EPISODE, userData = detailUserData(minutes = minutes, played = played))
	fun tabs(seasons: List<BaseItemDto>, chosen: String? = null, nextUp: BaseItemDto? = null) =
		DetailTabs.of(DetailRows.of(series, DetailRowSettings(), seasons), seasons, chosen, nextUp)

	fun DetailTabs?.open() = this?.selected?.season?.name

	test("the page starts with the season of the next episode") {
		val seasons = listOf(season(0), season(1), season(2), season(3))
		tabs(seasons, nextUp = episode().copy(seasonId = seasons[3].id)).open() shouldBe "S3"
	}

	test("without a next episode it is the first season not seen, never the specials") {
		tabs(listOf(season(0), season(1, played = true), season(2))).open() shouldBe "S2"
		tabs(listOf(season(0), season(1, played = true), season(2, played = true))).open() shouldBe "S1"
		tabs(listOf(season(0))).open() shouldBe "S0"
	}

	test("the tab the user went to stays, one that is gone does not") {
		val seasons = listOf(season(1), season(2))
		tabs(seasons, chosen = "season:${seasons[1].id}").open() shouldBe "S2"
		tabs(seasons, chosen = "similar")?.selected?.key shouldBe "similar"
		tabs(seasons, chosen = "season:${UUID.randomUUID()}").open() shouldBe "S1"
	}

	test("a series without seasons opens what it has, without anything there are no tabs") {
		tabs(emptyList())?.selected?.key shouldBe "upcoming"
		DetailTabs.of(emptyList(), emptyList(), null, null).shouldBeNull()
	}

	test("the open tab loads first, then the ones beside the seasons, then the nearest seasons") {
		val seasons = List(4) { season(it + 1) }
		val order = tabs(seasons, chosen = "season:${seasons[2].id}")!!.loadOrder().map { it.key }
		order.take(3) shouldContainExactly listOf("season:${seasons[2].id}", "upcoming", "similar")
		order.last() shouldBe "season:${seasons[0].id}"
	}

	test("of many seasons only the ones nearby load, and the ones seen before stay") {
		val seasons = List(30) { season(it + 1) }
		val open = tabs(seasons, chosen = "season:${seasons[9].id}")!!
		fun loaded(asked: Set<String> = emptySet()) = open.loadOrder(asked).mapNotNull { row -> seasons.firstOrNull { "season:${it.id}" == row.key }?.name }

		loaded() shouldContainExactlyInAnyOrder listOf("S8", "S9", "S10", "S11", "S12")
		loaded(setOf("season:${seasons[29].id}")) shouldContainExactlyInAnyOrder listOf("S8", "S9", "S10", "S11", "S12", "S30")
	}

	test("only tabs with something behind them show, seasons always do") {
		val seasons = listOf(season(1), season(2))
		val tabs = tabs(seasons)!!
		tabs.shown(emptySet()).map { it.key } shouldContainExactly seasons.map { "season:${it.id}" }
		tabs.shown(setOf("similar")).last().key shouldBe "similar"
	}

	test("a season starts at the next episode, or the first one not seen") {
		val episodes = listOf(episode(played = true), episode(), episode(played = true), episode())
		DetailTabs.start(episodes, episodes[3].id) shouldBe 3
		DetailTabs.start(episodes, UUID.randomUUID()) shouldBe 1
		DetailTabs.start(listOf(episode(played = true)), null) shouldBe 0
		DetailTabs.start(emptyList(), null) shouldBe 0
	}

	test("number and name of an episode, a special has no number") {
		val episode = episode().copy(name = "Pilot", indexNumber = 3, parentIndexNumber = 2)
		EpisodeTexts.title(episode) shouldBe "3. Pilot"
		EpisodeTexts.title(episode.copy(indexNumberEnd = 4)) shouldBe "3–4. Pilot"
		EpisodeTexts.title(episode.copy(name = null)) shouldBe "3."
		EpisodeTexts.title(episode.copy(parentIndexNumber = 0)) shouldBe "Pilot"
		EpisodeTexts.title(episode.copy(name = " ", indexNumber = null)).shouldBeNull()
	}

	test("the length of an episode and what is left of it") {
		val episode = episode(minutes = 7).copy(runTimeTicks = (29.minutes + 10.seconds).inWholeTicks)
		EpisodeTexts.minutes(episode) shouldBe 30
		EpisodeTexts.minutesLeft(episode) shouldBe 23
		EpisodeTexts.minutesLeft(episode(minutes = 0).copy(runTimeTicks = episode.runTimeTicks)).shouldBeNull()
		EpisodeTexts.minutesLeft(episode(minutes = 40).copy(runTimeTicks = episode.runTimeTicks)).shouldBeNull()
		EpisodeTexts.minutes(episode()).shouldBeNull()
	}

	test("a list told where to start begins there") {
		val memory = FocusMemory()
		memory.startAt(FocusAnchor("c", 2))
		memory.starts shouldBe 1
		memory.initialPosition(listOf("a", "b", "c", "d").anchorKeys { it }) shouldBe ScrollPosition(2, FocusMemory.IN_THE_MIDDLE)
	}
})
