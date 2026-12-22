package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.browsing.SortOption
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.item
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.userData
import org.jellyfin.androidtv.ui.tv.library.LibraryQueryKind
import org.jellyfin.androidtv.ui.tv.library.LibraryQueryState
import org.jellyfin.androidtv.ui.tv.library.matchesLibraryFilters
import org.jellyfin.sdk.model.api.BaseItemKind

class LibraryFilterTests : FunSpec({
	val watched = item(BaseItemKind.MOVIE, userData = userData(played = true))
	val favorite = item(BaseItemKind.MOVIE, userData = userData(favorite = true))
	val unknown = item(BaseItemKind.MOVIE, userData = null)

	test("without filters every changed item stays") {
		watched.matchesLibraryFilters(favoritesOnly = false, unwatchedOnly = false) shouldBe true
		unknown.matchesLibraryFilters(favoritesOnly = false, unwatchedOnly = false) shouldBe true
	}

	test("an item marked as played leaves the unwatched grid") {
		watched.matchesLibraryFilters(favoritesOnly = false, unwatchedOnly = true) shouldBe false
		favorite.matchesLibraryFilters(favoritesOnly = false, unwatchedOnly = true) shouldBe true
	}

	test("an item no longer a favorite leaves the favorites grid") {
		watched.matchesLibraryFilters(favoritesOnly = true, unwatchedOnly = false) shouldBe false
		favorite.matchesLibraryFilters(favoritesOnly = true, unwatchedOnly = false) shouldBe true
		unknown.matchesLibraryFilters(favoritesOnly = true, unwatchedOnly = false) shouldBe false
	}

	test("both filters must hold") {
		val both = item(BaseItemKind.MOVIE, userData = userData(favorite = true, played = true))
		both.matchesLibraryFilters(favoritesOnly = true, unwatchedOnly = true) shouldBe false
		favorite.matchesLibraryFilters(favoritesOnly = true, unwatchedOnly = true) shouldBe true
	}

	test("a query checks changed items with its own filters, artist grids ignore unwatched") {
		val sort = SortOption.forCollectionType(null).first()
		val unwatchedOnly = LibraryQueryState(sort = sort, unwatched = true)
		val artist = item(BaseItemKind.MUSIC_ARTIST, userData = userData(played = true))

		unwatchedOnly.matches(watched, LibraryQueryKind.ITEMS) shouldBe false
		unwatchedOnly.matches(artist, LibraryQueryKind.ARTISTS) shouldBe true
		LibraryQueryState(sort = sort, favorites = true).matches(artist, LibraryQueryKind.ARTISTS) shouldBe false
	}
})
