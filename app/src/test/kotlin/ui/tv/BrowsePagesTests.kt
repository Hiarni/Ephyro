package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.jellyfin.androidtv.constant.ChangeTriggerType
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.constant.LiveTvOption
import org.jellyfin.androidtv.ui.tv.browse.BrowseButton
import org.jellyfin.androidtv.ui.tv.browse.BrowsePages
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowQuery
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowSpec
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowTitle
import org.jellyfin.androidtv.ui.tv.browse.MusicRow
import org.jellyfin.androidtv.ui.tv.browse.withSizes
import org.jellyfin.androidtv.ui.tv.home.HomeRowLooks
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.KeepUntil
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.TimerInfoDto
import java.time.LocalDateTime
import java.util.UUID

private fun folder(type: BaseItemKind = BaseItemKind.COLLECTION_FOLDER, childCount: Int? = 5, seriesId: UUID? = null) = BaseItemDto(
	id = UUID.randomUUID(),
	type = type,
	name = "Folder",
	childCount = childCount,
	seriesId = seriesId,
)

private fun timer(name: String, start: LocalDateTime?, id: String? = UUID.randomUUID().toString(), program: BaseItemDto? = null) = TimerInfoDto(
	id = id,
	name = name,
	startDate = start,
	endDate = start?.plusHours(1),
	programInfo = program,
	channelId = UUID.randomUUID(),
	prePaddingSeconds = 0,
	postPaddingSeconds = 0,
	isPrePaddingRequired = false,
	isPostPaddingRequired = false,
	keepUntil = KeepUntil.UNTIL_DELETED,
)

private fun recording(name: String, created: LocalDateTime?) =
	BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.RECORDING, name = name, dateCreated = created)

private fun List<BrowseRowSpec>.keys() = map { it.key }
private fun BrowseRowSpec.items() = query.shouldBeInstanceOf<BrowseRowQuery.Items>().request
private fun BrowseRowSpec.names() = query.shouldBeInstanceOf<BrowseRowQuery.Fixed>().items.map { it.name }

class BrowsePagesTests : FunSpec({
	val now = LocalDateTime.of(2026, 5, 4, 20, 0)

	test("recently added shows as many titles as set, folders also what was watched") {
		listOf(BrowsePages.movies(folder(), 10), BrowsePages.shows(folder(), 10), BrowsePages.music(folder(), 10)).forEach { rows ->
			rows.first { it.key == "latest" }.query.shouldBeInstanceOf<BrowseRowQuery.Latest>().request.limit shouldBe 10
		}
		BrowsePages.folder(folder()).first { it.key == "latest" }.items().filters shouldBe setOf(ItemFilter.IS_UNPLAYED)
		val all = BrowsePages.folder(folder(), 10, latestWatched = true)
		all.first { it.key == "latest" }.items().run {
			limit shouldBe 10
			filters shouldBe null
		}
		// Only this row
		all.first { it.key == "resume" }.items().limit shouldBe 50
	}

	test("movies: rows, buttons and what makes them load again") {
		val rows = BrowsePages.movies(folder())
		rows.keys() shouldBe listOf("resume", "latest", "favorites", "collections", "views")
		rows.last().buttons shouldBe listOf(
			BrowseButton.SUGGESTED, BrowseButton.GRID, BrowseButton.BY_LETTER, BrowseButton.GENRES, BrowseButton.RANDOM,
		)
		rows[0].triggers shouldBe setOf(ChangeTriggerType.MoviePlayback)
		rows[1].triggers shouldBe setOf(ChangeTriggerType.MoviePlayback, ChangeTriggerType.LibraryUpdated)
		rows[2].triggers shouldBe setOf(ChangeTriggerType.LibraryUpdated, ChangeTriggerType.FavoriteUpdate)
		rows.map { it.pageSize } shouldBe listOf(0, 0, 60, 60, 0)
	}

	test("shows: next episodes and the favorite shows") {
		val rows = BrowsePages.shows(folder())
		rows.keys() shouldBe listOf("resume", "nextup", "latest", "favorites", "views")
		rows[3].items().includeItemTypes shouldBe setOf(BaseItemKind.SERIES)
		rows[2].query.shouldBeInstanceOf<BrowseRowQuery.Latest>().request.groupItems shouldBe true
		rows.last().buttons shouldBe listOf(BrowseButton.GRID, BrowseButton.BY_LETTER, BrowseButton.GENRES, BrowseButton.RANDOM)
	}

	test("music: the last played songs load again after music, the playlists always have the favorites") {
		val rows = BrowsePages.music(folder())
		rows.keys() shouldBe listOf("latest", "lastplayed", "favorites", "playlists", "views")
		rows[1].triggers shouldBe setOf(ChangeTriggerType.MusicPlayback, ChangeTriggerType.LibraryUpdated)
		rows[3].buttons shouldBe listOf(BrowseButton.FAVORITE_SONGS)
		rows[3].keepWithoutItems shouldBe true
	}

	test("music: each row has a size of its own, for each library") {
		val folder = folder()
		val looks = HomeRowLooks.parse("${MusicRow.LATEST.lookKey(folder.id)}=150/AUTO,${MusicRow.PLAYLISTS.lookKey(UUID.randomUUID())}=60/AUTO")
		val rows = BrowsePages.music(folder)
		val sized = rows.withSizes(MusicRow.sizes(looks, folder.id))

		sized.map { it.cards.height } shouldBe listOf(210, 140, 140, 140, 140)
		// Unchanged rows are equal, they are not loaded again
		sized.drop(1) shouldBe rows.drop(1)
		rows.map { it.key }.containsAll(MusicRow.entries.map { it.key }) shouldBe true
	}

	test("live TV: schedule and series only for users who manage recordings") {
		BrowsePages.liveTv(manage = false).last().buttons shouldBe listOf(BrowseButton.GUIDE, BrowseButton.RECORDINGS)
		BrowsePages.liveTv(manage = true).last().buttons shouldBe
			listOf(BrowseButton.GUIDE, BrowseButton.RECORDINGS, BrowseButton.SCHEDULE, BrowseButton.SERIES)
		BrowsePages.liveTv(manage = true).keys() shouldBe
			listOf("onnow", "comingup", "favoritechannels", "otherchannels", "recentrecordings", "views")
		BrowseButton.SCHEDULE.id shouldBe LiveTvOption.LIVE_TV_SCHEDULE_OPTION_ID
	}

	test("live TV: recordings of the last day and week and the next timers on top, only when there are any") {
		BrowsePages.liveTvTop(emptyList(), emptyList(), now).shouldBeEmpty()

		val rows = BrowsePages.liveTvTop(
			recordings = listOf(
				recording("today", now.minusHours(2)),
				recording("week", now.minusDays(3)),
				recording("old", now.minusDays(9)),
				recording("undated", null),
			),
			timers = listOf(timer("soon", now.plusHours(3)), timer("later", now.plusDays(2)), timer("undated", null)),
			now = now,
		)
		rows.keys() shouldBe listOf("past24hours", "next24hours", "pastweek")
		rows.map { it.names() } shouldBe listOf(listOf("today"), listOf("soon"), listOf("week"))
	}

	test("schedule: a row for each day in order, timers without a start time are left out") {
		val rows = BrowsePages.schedule(
			listOf(
				timer("c", now.plusDays(1)),
				timer("b", now.plusHours(2)),
				timer("a", now.plusHours(1)),
				timer("undated", null),
			)
		)
		rows.map { it.title } shouldBe listOf(
			BrowseRowTitle.Day(now.toLocalDate().atStartOfDay()),
			BrowseRowTitle.Day(now.toLocalDate().plusDays(1).atStartOfDay()),
		)
		rows.map { it.names() } shouldBe listOf(listOf("a", "b"), listOf("c"))
	}

	test("a timer without its program shows itself, one with a program shows that") {
		val own = BrowsePages.next24Hours(listOf(timer("own", now)), now).shouldNotBeNull()
		val item = own.query.shouldBeInstanceOf<BrowseRowQuery.Fixed>().items.single()
		item.name shouldBe "own"
		item.type shouldBe BaseItemKind.PROGRAM
		item.locationType shouldBe LocationType.VIRTUAL
		item.timerId.shouldNotBeNull()

		val program = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.PROGRAM, name = "program", startDate = now)
		BrowsePages.next24Hours(listOf(timer("own", now, program = program)), now)?.names() shouldBe listOf("program")
		BrowsePages.next24Hours(listOf(timer("broken", now, id = null)), now).shouldBeNull()
	}

	test("a folder starts with continue watching and latest, an empty one has nothing") {
		BrowsePages.folder(folder()).keys() shouldBe listOf("resume", "latest", "items")
		// Several episodes may have played in a row, all of their cards have to follow
		val videos = setOf(ChangeTriggerType.MoviePlayback, ChangeTriggerType.TvPlayback)
		(BrowsePages.folder(folder()) + BrowsePages.collection(folder())).forEach { it.triggers shouldBe videos }
		BrowsePages.folder(folder(BaseItemKind.CHANNEL_FOLDER_ITEM, childCount = null)).keys() shouldBe listOf("latest", "items")
		BrowsePages.folder(folder(BaseItemKind.CHANNEL, childCount = null)).keys() shouldBe listOf("items")
		BrowsePages.folder(folder(BaseItemKind.FOLDER, childCount = 0)).shouldBeEmpty()
		BrowsePages.folder(folder(BaseItemKind.COLLECTION_FOLDER, childCount = 0)).keys() shouldBe listOf("resume", "latest", "items")
	}

	test("a season has its name as title, then extras, the other seasons and the show") {
		val series = UUID.randomUUID()
		val season = folder(BaseItemKind.SEASON, seriesId = series)
		val rows = BrowsePages.folder(season)
		rows.keys() shouldBe listOf("items", "specials", "seasons", "series")
		rows[0].title shouldBe BrowseRowTitle.Text("Folder")
		rows[1].cards.imageType shouldBe ImageType.THUMB
		rows[2].items().parentId shouldBe series
		rows[2].items().excludeItemIds shouldBe setOf(season.id)
		rows[3].items().ids shouldBe setOf(series)
	}

	test("a collection has movies, shows and the rest") {
		BrowsePages.collection(folder(BaseItemKind.BOX_SET)).keys() shouldBe listOf("movies", "series", "other")
	}

	test("letters: # comes before the first letter, an empty library has nothing") {
		val rows = BrowsePages.letters(folder(), "Series", "ABC")
		rows.map { (it.title as BrowseRowTitle.Text).text } shouldContainExactly listOf("#", "A", "B", "C")
		rows[0].items().nameLessThan shouldBe "A"
		rows[0].items().nameStartsWith.shouldBeNull()
		rows[2].items().nameStartsWith shouldBe "B"
		rows.all { it.items().includeItemTypes == setOf(BaseItemKind.SERIES) && it.pageSize == 40 && it.cards.showInfo } shouldBe true
		BrowsePages.letters(folder(childCount = 0), "Series", "ABC").shouldBeEmpty()
	}

	test("letters: an alphabet with spaces or a letter twice gives every letter one row") {
		BrowsePages.letters(folder(), "Series", "A B GGH").keys() shouldBe listOf("letter-#", "letter-A", "letter-B", "letter-G", "letter-H")
	}

	test("genres ask by name, also two genres of the same name keep rows of their own") {
		val rock = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.GENRE, name = "Rock")
		val rows = BrowsePages.genres(folder(), "MusicAlbum", listOf(rock, rock.copy(id = UUID.randomUUID())))
		rows.keys().toSet().size shouldBe 2
		rows[0].items().genres shouldBe setOf("Rock")
	}
})
