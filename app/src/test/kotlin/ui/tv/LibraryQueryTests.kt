package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.browsing.SortOption
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.tv.card.CardModel
import org.jellyfin.androidtv.ui.tv.library.LibraryEntry
import org.jellyfin.androidtv.ui.tv.library.LibraryLetterIndex
import org.jellyfin.androidtv.ui.tv.library.LibraryNameRange
import org.jellyfin.androidtv.ui.tv.library.LibraryQueryKind
import org.jellyfin.androidtv.ui.tv.library.LibraryQueryState
import org.jellyfin.androidtv.ui.tv.library.LibrarySettings
import org.jellyfin.androidtv.ui.tv.library.chips
import org.jellyfin.androidtv.ui.tv.library.libraryAlbumArtistsRequest
import org.jellyfin.androidtv.ui.tv.library.libraryArtistsRequest
import org.jellyfin.androidtv.ui.tv.library.libraryItemsRequest
import org.jellyfin.androidtv.ui.tv.library.libraryLetterPlace
import org.jellyfin.androidtv.ui.tv.library.libraryLetterRange
import org.jellyfin.androidtv.ui.tv.library.libraryMediaDetailsRequest
import org.jellyfin.androidtv.ui.tv.library.libraryNames
import org.jellyfin.androidtv.ui.tv.library.libraryPart
import org.jellyfin.androidtv.ui.browsing.BrowsingUtils
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import java.util.UUID

class LibraryQueryTests : FunSpec({
	val movies = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.COLLECTION_FOLDER, collectionType = CollectionType.MOVIES)
	val music = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.COLLECTION_FOLDER, collectionType = CollectionType.MUSIC)
	val choices = SortOption.forCollectionType(CollectionType.MOVIES)
	val byName = choices.first { it.value == ItemSortBy.SORT_NAME }
	val byDateAdded = choices.first { it.value == ItemSortBy.DATE_CREATED }

	test("the include type of the music overview picks the kind of grid") {
		LibraryQueryKind.fromIncludeType(null) shouldBe LibraryQueryKind.ITEMS
		LibraryQueryKind.fromIncludeType("Artist") shouldBe LibraryQueryKind.ARTISTS
		LibraryQueryKind.fromIncludeType("AlbumArtist") shouldBe LibraryQueryKind.ALBUM_ARTISTS
		LibraryQueryKind.fromIncludeType("Something") shouldBe LibraryQueryKind.ITEMS
	}

	test("the collections are asked for by their type, which servers from version 12 on need") {
		val folder = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.COLLECTION_FOLDER, collectionType = CollectionType.BOXSETS)
		val request = BrowsingUtils.createBrowseGridItemsRequest(folder)
		request.includeItemTypes shouldBe setOf(BaseItemKind.BOX_SET)
		request.recursive shouldBe true
		request.parentId shouldBe folder.id
	}

	test("only a music library lists artists, as in the old grid") {
		LibraryQueryKind.forFolder(music, "Artist") shouldBe LibraryQueryKind.ARTISTS
		LibraryQueryKind.forFolder(music, "AlbumArtist") shouldBe LibraryQueryKind.ALBUM_ARTISTS
		LibraryQueryKind.forFolder(movies, "Artist") shouldBe LibraryQueryKind.ITEMS
		val folder = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.FOLDER, collectionType = CollectionType.MUSIC)
		LibraryQueryKind.forFolder(folder, "Artist") shouldBe LibraryQueryKind.ITEMS
	}

	test("each kind hands the launcher its query type") {
		LibraryQueryKind.ITEMS.queryType shouldBe QueryType.Items
		LibraryQueryKind.ARTISTS.queryType shouldBe QueryType.Artists
		LibraryQueryKind.ALBUM_ARTISTS.queryType shouldBe QueryType.AlbumArtists
	}

	test("an item request sorts by the chosen field, then the name, and carries every filter") {
		val query = LibraryQueryState(sort = byDateAdded, favorites = true, unwatched = true, genre = "Action", letter = "B")
		val request = libraryItemsRequest(movies, query)

		request.parentId shouldBe movies.id
		request.includeItemTypes shouldBe setOf(BaseItemKind.MOVIE)
		request.recursive shouldBe true
		request.sortBy shouldBe setOf(ItemSortBy.DATE_CREATED, ItemSortBy.SORT_NAME)
		request.sortOrder shouldBe setOf(SortOrder.DESCENDING)
		request.filters shouldBe setOf(ItemFilter.IS_FAVORITE, ItemFilter.IS_UNPLAYED)
		request.genres shouldBe setOf("Action")
		request.nameStartsWith shouldBe "B"
		request.startIndex.shouldBeNull()
		request.limit.shouldBeNull()
	}

	test("the header asks for the media details of one title alone: its sources with their streams, nothing else") {
		val id = UUID.randomUUID()
		val request = libraryMediaDetailsRequest(id)
		request.ids.orEmpty().toList() shouldBe listOf(id)
		request.fields.orEmpty().toSet() shouldBe setOf(ItemFields.MEDIA_SOURCES)
		request.enableImages shouldBe false
		request.enableUserData shouldBe false
		request.enableTotalRecordCount shouldBe false
	}

	test("every grid request asks only for what cards, header and letter bar show, nothing the server looks up per item") {
		val query = LibraryQueryState(sort = byName)
		val expected = setOf(
			ItemFields.SORT_NAME,
			ItemFields.PRIMARY_IMAGE_ASPECT_RATIO,
			ItemFields.CHILD_COUNT,
			ItemFields.ITEM_COUNTS,
			ItemFields.CUMULATIVE_RUN_TIME_TICKS,
			ItemFields.DISPLAY_PREFERENCES_ID,
		)
		libraryItemsRequest(movies, query).fields.orEmpty().toSet() shouldBe expected
		libraryArtistsRequest(music, query).fields.orEmpty().toSet() shouldBe expected
		libraryAlbumArtistsRequest(music, query).fields.orEmpty().toSet() shouldBe expected
		// Every field it keeps is one the grid asked for so far
		(expected - ItemRepository.itemFields - ItemFields.SORT_NAME) shouldBe emptySet()
		val heavyFields = listOf(
			ItemFields.MEDIA_SOURCES,
			ItemFields.CHAPTERS,
			ItemFields.TRICKPLAY,
			ItemFields.MEDIA_STREAMS,
			ItemFields.OVERVIEW,
		)
		for (heavy in heavyFields) {
			(heavy in expected) shouldBe false
		}
	}

	test("an item request without filters sends none") {
		val request = libraryItemsRequest(movies, LibraryQueryState(sort = byName))

		request.sortBy shouldBe setOf(ItemSortBy.SORT_NAME)
		request.sortOrder shouldBe setOf(SortOrder.ASCENDING)
		request.filters.shouldBeNull()
		request.genres.shouldBeNull()
		request.nameStartsWith.shouldBeNull()
	}

	test("an artist request keeps favorites, genre and letter but never filters by unwatched") {
		val query = LibraryQueryState(sort = byDateAdded, favorites = true, unwatched = true, genre = "Rock", letter = "C")
		val request = libraryArtistsRequest(music, query)

		request.parentId shouldBe music.id
		request.sortBy shouldBe setOf(ItemSortBy.DATE_CREATED, ItemSortBy.SORT_NAME)
		request.sortOrder shouldBe setOf(SortOrder.DESCENDING)
		request.filters shouldBe setOf(ItemFilter.IS_FAVORITE)
		request.genres shouldBe setOf("Rock")
		request.nameStartsWith shouldBe "C"
	}

	test("an album artist request is built the same way") {
		val query = LibraryQueryState(sort = byName, unwatched = true, genre = "Jazz")
		val request = libraryAlbumArtistsRequest(music, query)

		request.parentId shouldBe music.id
		request.sortBy shouldBe setOf(ItemSortBy.SORT_NAME)
		request.sortOrder shouldBe setOf(SortOrder.ASCENDING)
		request.filters.shouldBeNull()
		request.genres shouldBe setOf("Jazz")
		request.nameStartsWith.shouldBeNull()
	}

	test("artist grids hide the unwatched chip, letters only go with sorting by name") {
		val query = LibraryQueryState(sort = byName, unwatched = true, letter = "D")

		query.chips(LibraryQueryKind.ITEMS).unwatched shouldBe true
		query.chips(LibraryQueryKind.ARTISTS).unwatched.shouldBeNull()
		query.chips(LibraryQueryKind.ALBUM_ARTISTS).unwatched.shouldBeNull()
		query.chips(LibraryQueryKind.ITEMS).letters shouldBe true
		query.chips(LibraryQueryKind.ITEMS).activeLetter shouldBe "D"
		query.copy(sort = byDateAdded).chips(LibraryQueryKind.ITEMS).letters shouldBe false
	}

	test("the stored sort field picks its option, an unknown one falls back to the name") {
		LibrarySettings(sortBy = ItemSortBy.DATE_CREATED, sortOrder = SortOrder.DESCENDING).sortOption(choices) shouldBe byDateAdded
		LibrarySettings(sortBy = ItemSortBy.DATE_CREATED).sortOption(choices) shouldBe byDateAdded.reversed()
		LibrarySettings(sortBy = null).sortOption(choices) shouldBe byName
		LibrarySettings(sortBy = ItemSortBy.ALBUM).sortOption(choices) shouldBe byName
	}

	test("the defaults are those of the library preferences") {
		val defaults = LibrarySettings()
		defaults.sortBy shouldBe ItemSortBy.SORT_NAME
		defaults.sortOrder shouldBe SortOrder.ASCENDING
		defaults.favorites shouldBe false
		defaults.unwatched shouldBe false
		defaults.posterScale shouldBe 100
	}

	test("a page keeps the query, a count adds the name range and asks for one item without images") {
		val query = LibraryQueryState(sort = byName, letter = "M", favorites = true)
		val request = libraryItemsRequest(movies, query)

		val page = request.libraryPart(100, 100, null)
		page shouldBe request.copy(startIndex = 100, limit = 100)

		val count = request.libraryPart(0, 1, LibraryNameRange(lessThan = "d"))
		count.nameLessThan shouldBe "d"
		count.nameStartsWithOrGreater.shouldBeNull()
		count.nameStartsWith shouldBe "M"
		count.filters shouldBe request.filters
		count.sortBy shouldBe request.sortBy
		count.limit shouldBe 1
		count.enableImages shouldBe false
		count.enableTotalRecordCount shouldBe true

		val artists = libraryArtistsRequest(music, query).libraryPart(0, 1, LibraryNameRange(startsWithOrGreater = "n"))
		artists.nameStartsWithOrGreater shouldBe "n"
		artists.nameLessThan.shouldBeNull()
		artists.limit shouldBe 1
		val albumArtists = libraryAlbumArtistsRequest(music, query).libraryPart(0, 1, LibraryNameRange(lessThan = "b"))
		albumArtists.nameLessThan shouldBe "b"
		albumArtists.enableTotalRecordCount shouldBe true
	}

	test("the letter index keeps the query and its order but asks for every item with nothing but the sort name") {
		val query = LibraryQueryState(sort = byName.copy(order = SortOrder.DESCENDING), favorites = true, genre = "Drama")
		val request = libraryItemsRequest(movies, query)
		val names = request.libraryNames()

		names shouldBe request.copy(
			fields = setOf(ItemFields.SORT_NAME),
			enableImages = false,
			enableUserData = false,
			enableTotalRecordCount = false,
		)
		names.startIndex.shouldBeNull()
		names.limit.shouldBeNull()
		names.sortOrder shouldBe setOf(SortOrder.DESCENDING)

		val artists = libraryArtistsRequest(music, query).libraryNames()
		artists.fields shouldBe setOf(ItemFields.SORT_NAME)
		artists.enableImages shouldBe false
		artists.filters shouldBe setOf(ItemFilter.IS_FAVORITE)
		val albumArtists = libraryAlbumArtistsRequest(music, query).libraryNames()
		albumArtists.enableUserData shouldBe false
		albumArtists.genres shouldBe setOf("Drama")
	}

	test("the letter index counts like the server: lower case sort names in code point order, ascending, descending and #") {
		val index = LibraryLetterIndex(listOf("1984", "Alien", "alien 2", "Brazil", "casablanca", "Zodiac"))

		index.count(libraryLetterRange("A", SortOrder.ASCENDING)!!) shouldBe 1
		index.count(libraryLetterRange("C", SortOrder.ASCENDING)!!) shouldBe 4
		index.count(libraryLetterRange("D", SortOrder.ASCENDING)!!) shouldBe 5
		// Descending everything from the next letter on comes first, digits and signs after every letter
		index.count(libraryLetterRange("B", SortOrder.DESCENDING)!!) shouldBe 2
		index.count(libraryLetterRange("#", SortOrder.DESCENDING)!!) shouldBe 5
		index.count(libraryLetterRange("Z", SortOrder.DESCENDING)!!) shouldBe 0
		index.size shouldBe 6
	}

	test("a place from the letter index that does not fit the loaded titles moves to the nearest one that does") {
		fun entry(name: String) = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, name = name, sortName = name.lowercase())
			.let { LibraryEntry(it, BaseItemDtoBaseRowItem(it), CardModel(it.id.toString(), it.id, name, null, null, null, 0f, 0f, 0)) }
		val entries = listOf("Alien", "Brazil", "Brother", "Casablanca", "Cube").map(::entry)
		val range = libraryLetterRange("C", SortOrder.ASCENDING)!!

		libraryLetterPlace(3, entries, range) shouldBe 3
		// A title came before the letter since the index was made, or one left
		libraryLetterPlace(2, entries, range) shouldBe 3
		libraryLetterPlace(4, entries, range) shouldBe 3
		// Beyond the loaded titles nothing can be checked
		libraryLetterPlace(5, entries, range) shouldBe 5
		// No loaded title has the letter or comes after it: the place lies beyond them, only a count can tell
		libraryLetterPlace(2, entries.take(3), range).shouldBeNull()
	}
})
