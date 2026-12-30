package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.tv.details.DetailAction
import org.jellyfin.androidtv.ui.tv.details.DetailActions
import org.jellyfin.androidtv.ui.tv.details.DetailLayout
import org.jellyfin.androidtv.ui.tv.details.DetailRights
import org.jellyfin.androidtv.ui.tv.details.DetailRowSettings
import org.jellyfin.androidtv.ui.tv.details.DetailRows
import org.jellyfin.androidtv.ui.tv.details.DetailState
import org.jellyfin.sdk.model.api.BaseItemKind
import java.time.LocalDateTime

class DetailLayoutTests : FunSpec({
	val now = LocalDateTime.of(2026, 12, 23, 20, 0)
	val movie = DetailState(detailItem(BaseItemKind.MOVIE).copy(userData = detailUserData(minutes = 4), canDelete = true))
	fun buttons(state: DetailState, layout: DetailLayout) =
		DetailActions.buttons(state, DetailRights(manageRecordings = false, trailer = true), now, layout)

	val seasons = List(2) { detailItem(BaseItemKind.SEASON).copy(indexNumber = it + 1) }

	fun rows(kind: BaseItemKind, layout: DetailLayout) =
		DetailRows.of(detailItem(kind), DetailRowSettings(layout = layout), seasons.takeIf { kind == BaseItemKind.SERIES }.orEmpty())
			.map { it.key }

	test("hidden buttons are gone, also from the menu, the ones that play stay") {
		val result = buttons(movie, DetailLayout(hidden = setOf("PLAY", "RESUME", "TRAILER", "FAVORITE", "PLAYLIST", "DELETE")))
		result.shown.map { it.action } shouldContainExactly listOf(DetailAction.RESUME, DetailAction.PLAY, DetailAction.WATCHLIST, DetailAction.WATCHED)
		result.menu shouldBe emptyList()
	}

	test("a page never loses its last button") {
		val person = DetailState(detailItem(BaseItemKind.PERSON))
		buttons(person, DetailLayout(hidden = setOf("FAVORITE", "TRAILER"))).shown.isNotEmpty() shouldBe true
	}

	test("in an own order the last buttons move into the menu, not the favorite") {
		val keys = DetailLayout.buttons.map { it.name }
		var layout = DetailLayout()
		repeat(keys.size) { layout = layout.move(keys, "FAVORITE", -1) }
		val result = buttons(movie, layout)
		result.shown.first().action shouldBe DetailAction.FAVORITE
		result.shown.last().action shouldBe DetailAction.MORE
		result.menu.map { it.action } shouldContainExactly listOf(DetailAction.TRAILER, DetailAction.WATCHLIST, DetailAction.WATCHED, DetailAction.PLAYLIST, DetailAction.DELETE)
	}

	test("rows follow the order and what is hidden") {
		val plain = rows(BaseItemKind.SERIES, DetailLayout())
		val changed = rows(BaseItemKind.SERIES, DetailLayout(order = listOf("similar", "seasons"), hidden = setOf("upcoming")))
		plain.contains("upcoming") shouldBe true
		changed.contains("upcoming") shouldBe false
		changed shouldContainExactly listOf("similar") + seasons.map { "season:${it.id}" }
		changed.toSet() shouldBe plain.toSet() - "upcoming"
		rows(BaseItemKind.SERIES, DetailLayout(hidden = setOf("seasons"))) shouldContainExactly listOf("upcoming", "similar")
	}

	test("the works of a person are not touched") {
		rows(BaseItemKind.PERSON, DetailLayout(order = listOf("similar"), hidden = setOf("movies"))) shouldBe rows(BaseItemKind.PERSON, DetailLayout())
	}
})
