package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.constant.ChangeTriggerType
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.constant.withWatchlist
import org.jellyfin.androidtv.ui.home.HomeBackdrop
import org.jellyfin.androidtv.ui.tv.home.HomeRowDef
import org.jellyfin.androidtv.ui.tv.home.HomeRowDefs
import org.jellyfin.androidtv.ui.tv.home.HomeRowLook
import org.jellyfin.androidtv.ui.tv.home.HomeRowQuery
import org.jellyfin.androidtv.ui.tv.home.HomeRowSettings
import org.jellyfin.androidtv.ui.tv.rows.RowPrefetcher
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import java.util.UUID
import org.jellyfin.sdk.model.api.MediaType

class HomeRowDefsTests : FunSpec({
	fun library(type: CollectionType?, name: String = type.toString()) =
		BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.COLLECTION_FOLDER, collectionType = type, name = name)

	test("rows keep the order of the sections, latest gets one row per library") {
		val movies = library(CollectionType.MOVIES)
		val shows = library(CollectionType.TVSHOWS)
		val rows = HomeRowDefs.of(
			HomeRowSettings(listOf(HomeSectionType.RESUME, HomeSectionType.LATEST_MEDIA, HomeSectionType.NEXT_UP)),
			listOf(movies, shows),
		)
		rows.map { it.key } shouldBe listOf("resume", "latestmedia:${movies.id}", "latestmedia:${shows.id}", "nextup")
		rows[1].libraryName shouldBe movies.name
		// New items, and what the cards show of the ones there: the watched state and the favorites
		rows[1].triggers shouldBe setOf(
			ChangeTriggerType.LibraryUpdated,
			ChangeTriggerType.TvPlayback,
			ChangeTriggerType.MoviePlayback,
			ChangeTriggerType.MusicPlayback,
			ChangeTriggerType.FavoriteUpdate,
		)
		rows[0].triggers shouldBe rows[1].triggers - ChangeTriggerType.LibraryUpdated
		rows[3].triggers shouldBe setOf(ChangeTriggerType.TvPlayback, ChangeTriggerType.FavoriteUpdate)
	}

	test("latest shows as many titles as set, a row with a number of its own that many") {
		val movies = library(CollectionType.MOVIES)
		val shows = library(CollectionType.TVSHOWS)
		HomeRowDefs.of(
			HomeRowSettings(
				listOf(HomeSectionType.LATEST_MEDIA),
				looks = mapOf(HomeBackdrop.latestKey(shows.id) to HomeRowLook(count = 5)),
				latestCount = 20,
				latestWatched = true,
			),
			listOf(movies, shows),
		).map { it.query } shouldBe
			listOf(HomeRowQuery.Latest(movies.id, 20, watched = true), HomeRowQuery.Latest(shows.id, 5, watched = true))
	}

	test("latest leaves out unsupported libraries and those excluded on the server") {
		val movies = library(CollectionType.MOVIES)
		val excluded = library(CollectionType.TVSHOWS)
		val libraries = listOf(movies, excluded) +
			listOf(CollectionType.PLAYLISTS, CollectionType.LIVETV, CollectionType.BOXSETS, CollectionType.BOOKS).map { library(it) }
		HomeRowDefs.latestLibraries(libraries, listOf(excluded.id)) shouldBe listOf(movies)
	}

	test("the watchlist follows what the user is watching unless it has a place of its own") {
		val watchlist = HomeSectionType.WATCHLIST
		listOf(HomeSectionType.RESUME, HomeSectionType.NEXT_UP, HomeSectionType.LATEST_MEDIA).withWatchlist() shouldBe
			listOf(HomeSectionType.RESUME, HomeSectionType.NEXT_UP, watchlist, HomeSectionType.LATEST_MEDIA)
		listOf(HomeSectionType.LATEST_MEDIA).withWatchlist() shouldBe listOf(watchlist, HomeSectionType.LATEST_MEDIA)
		listOf(HomeSectionType.LATEST_MEDIA, watchlist).withWatchlist() shouldBe listOf(HomeSectionType.LATEST_MEDIA, watchlist)
		HomeRowDefs.of(HomeRowSettings(listOf(watchlist)), emptyList()).single().query shouldBe HomeRowQuery.Watchlist
	}

	test("the favorites only show where the user put them") {
		val sections = listOf(HomeSectionType.FAVORITES, HomeSectionType.RESUME)
		HomeRowDefs.of(HomeRowSettings(sections), emptyList()).map { it.query } shouldBe
			listOf(HomeRowQuery.Favorites, HomeRowQuery.Resume(MediaType.VIDEO))
		listOf(HomeSectionType.RESUME).withWatchlist() shouldNotContain HomeSectionType.FAVORITES
	}

	test("tiles only show when turned on, small and large the other way round than on the server") {
		val sections = listOf(HomeSectionType.LIBRARY_TILES_SMALL, HomeSectionType.LIBRARY_BUTTONS)
		HomeRowDefs.of(HomeRowSettings(sections), emptyList()).shouldBeEmpty()
		HomeRowDefs.of(HomeRowSettings(sections, libraryTiles = true), emptyList()).map { it.cardHeight } shouldBe
			listOf(HomeRowDef.LARGE_TILE_HEIGHT, HomeRowDef.SMALL_TILE_HEIGHT)
	}

	test("Live TV needs access and brings the buttons above the programs") {
		val sections = listOf(HomeSectionType.LIVE_TV)
		HomeRowDefs.of(HomeRowSettings(sections), emptyList()).shouldBeEmpty()
		HomeRowDefs.of(HomeRowSettings(sections, liveTvAccess = true, manageRecordings = true), emptyList()).map { it.query } shouldBe
			listOf(HomeRowQuery.LiveTvButtons(manage = true), HomeRowQuery.OnNow)
	}

	test("a section chosen twice keeps unique keys, books and none have no row") {
		val sections = listOf(HomeSectionType.RESUME, HomeSectionType.RESUME, HomeSectionType.RESUME_BOOK, HomeSectionType.NONE)
		HomeRowDefs.of(HomeRowSettings(sections), emptyList()).map { it.key } shouldBe listOf("resume", "resume#2")
	}

	test("cache names never hold a time, so next up is found again on the next start") {
		HomeRowQuery.NextUp(30).cacheName shouldBe "nextup-30"
		HomeRowQuery.OnNow.cacheName shouldBe null
	}

	test("covers load ahead in the direction of the selection, within the rows") {
		RowPrefetcher.prefetchRows(index = 0, count = 4, forward = true) shouldBe listOf(1, 2)
		RowPrefetcher.prefetchRows(index = 3, count = 4, forward = true).shouldBeEmpty()
		RowPrefetcher.prefetchRows(index = 1, count = 4, forward = false) shouldBe listOf(0)
	}
})
