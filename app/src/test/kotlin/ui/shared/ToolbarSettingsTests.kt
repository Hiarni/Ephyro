package org.jellyfin.androidtv.ui.shared.toolbar

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import java.util.UUID

class ToolbarSettingsTests : FunSpec({
	fun library(id: Long) = BaseItemDto(id = UUID(0, id), type = BaseItemKind.COLLECTION_FOLDER, mediaType = MediaType.UNKNOWN)

	val movies = library(1)
	val series = library(2)
	val libraries = listOf(movies, series)

	fun settings(order: String = "", hidden: String = ""): Pair<ToolbarSettings, UserPreferences> {
		val preferences = mockk<UserPreferences>(relaxed = true) {
			every { this@mockk[UserPreferences.toolbarOrder] } returns order
			every { this@mockk[UserPreferences.toolbarHidden] } returns hidden
		}
		return ToolbarSettings(preferences) to preferences
	}

	test("by default home, the libraries, favorites, the watchlist and search") {
		val choice = settings().first.choice.value
		choice.shown(libraries, null) shouldContainExactly
			listOf(ToolbarEntry.Home, ToolbarEntry.Library(movies), ToolbarEntry.Library(series), ToolbarEntry.Favorites, ToolbarEntry.Watchlist, ToolbarEntry.Search)
	}

	test("moving and hiding are saved and shown at once") {
		val (settings, preferences) = settings()
		settings.move(libraries, ToolbarEntry.Search, -4)
		settings.setHidden(ToolbarEntry.Library(movies), true)

		settings.choice.value.shown(libraries, null) shouldContainExactly
			listOf(ToolbarEntry.Home, ToolbarEntry.Search, ToolbarEntry.Library(series), ToolbarEntry.Favorites, ToolbarEntry.Watchlist)
		verify { preferences[UserPreferences.toolbarOrder] = "home,search,${movies.id},${series.id},favorites,watchlist" }
		verify { preferences[UserPreferences.toolbarHidden] = movies.id.toString() }

		settings.setHidden(ToolbarEntry.Library(movies), false)
		settings.choice.value.hidden shouldBe emptySet()
	}

	test("the button of the open screen and home always show") {
		val choice = settings(hidden = "home,favorites,watchlist,search").first.choice.value
		choice.shown(emptyList(), ToolbarEntry.Search) shouldContainExactly listOf(ToolbarEntry.Home, ToolbarEntry.Search)
		choice.shown(emptyList(), null) shouldContainExactly listOf(ToolbarEntry.Home)
	}

	test("before the libraries are known nothing is lost") {
		val (settings, preferences) = settings(order = "${series.id},${movies.id},home,favorites,search")
		settings.move(emptyList(), ToolbarEntry.Search, -2)
		verify { preferences[UserPreferences.toolbarOrder] = "${series.id},${movies.id},home,search,favorites,watchlist" }
	}
})
