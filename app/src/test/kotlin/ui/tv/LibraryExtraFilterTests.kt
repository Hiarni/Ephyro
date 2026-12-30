package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.browsing.SortOption
import org.jellyfin.androidtv.ui.tv.library.LibraryFilter
import org.jellyfin.androidtv.ui.tv.library.LibraryQueryKind
import org.jellyfin.androidtv.ui.tv.library.LibraryQueryState
import org.jellyfin.androidtv.ui.tv.library.LibraryStudio
import org.jellyfin.androidtv.ui.tv.library.chips
import org.jellyfin.androidtv.ui.tv.library.decadesOf
import org.jellyfin.androidtv.ui.tv.library.libraryFilters
import org.jellyfin.androidtv.ui.tv.library.libraryItemsRequest
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import java.util.UUID

private fun library(type: CollectionType?, kind: BaseItemKind = BaseItemKind.COLLECTION_FOLDER) =
	BaseItemDto(id = UUID.randomUUID(), type = kind, collectionType = type)

class LibraryExtraFilterTests : FunSpec({
	val query = LibraryQueryState(SortOption(R.string.lbl_name, ItemSortBy.SORT_NAME, SortOrder.ASCENDING))

	test("each library offers what its items have") {
		libraryFilters(library(CollectionType.MOVIES), LibraryQueryKind.ITEMS) shouldBe LibraryFilter.entries
		libraryFilters(library(CollectionType.TVSHOWS), LibraryQueryKind.ITEMS) shouldBe listOf(LibraryFilter.DECADE, LibraryFilter.STUDIO)
		libraryFilters(library(CollectionType.MUSIC), LibraryQueryKind.ARTISTS) shouldBe emptyList()
		libraryFilters(library(null, BaseItemKind.FOLDER), LibraryQueryKind.ITEMS) shouldBe emptyList()
	}

	test("decades from the years, newest first") {
		decadesOf(listOf(1999, 2004, 0, 1990, 2010, 2000)) shouldBe listOf(2010, 2000, 1990)
		decadesOf(emptyList()) shouldBe emptyList()
	}

	test("the filters go to the server together and are counted") {
		val studio = LibraryStudio(UUID.randomUUID(), "Studio")
		val filtered = query.copy(decade = 1990, uhd = true, studio = studio, genre = "Drama")
		val request = libraryItemsRequest(library(CollectionType.MOVIES), filtered)
		request.years shouldBe (1990..1999).toSet()
		request.is4k shouldBe true
		request.studioIds shouldBe setOf(studio.id)
		request.genres shouldBe setOf("Drama")
		filtered.chips(LibraryQueryKind.ITEMS).extraFilters shouldBe 3
		filtered.withoutExtraFilters() shouldBe query.copy(genre = "Drama")

		val plain = libraryItemsRequest(library(CollectionType.MOVIES), query)
		plain.years.shouldBeNull()
		plain.is4k.shouldBeNull()
		plain.studioIds.shouldBeNull()
	}
})
