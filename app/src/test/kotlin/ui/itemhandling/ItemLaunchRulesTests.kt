package org.jellyfin.androidtv.ui.itemhandling

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.jellyfin.androidtv.constant.LiveTvOption
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.data.model.ChapterItemInfo
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.folder
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.item
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.queueRow
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.row
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.track
import org.jellyfin.androidtv.ui.player.photo.PhotoPlayerPage
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.BaseItemPerson
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import org.jellyfin.sdk.model.api.SortOrder
import java.util.UUID

class ItemLaunchRulesTests : FunSpec({
	val idle = AudioState()
	val plain = LaunchContext()

	fun decide(card: BaseRowItem, context: LaunchContext = plain, audio: AudioState = idle) =
		ItemLaunchRules.decide(card, context, audio)

	test("library tiles go to the user view routing") {
		val view = item(BaseItemKind.USER_VIEW, folder = true)
		decide(row(view)) shouldBe ItemLaunchAction.UserView(view)
		val collection = item(BaseItemKind.COLLECTION_FOLDER, folder = true)
		decide(row(collection)) shouldBe ItemLaunchAction.UserView(collection)
	}

	test("series and artists open their details, albums and playlists the track list") {
		val series = folder(BaseItemKind.SERIES)
		decide(row(series)) shouldBe ItemLaunchAction.Details(series.id)
		val artist = folder(BaseItemKind.MUSIC_ARTIST)
		decide(row(artist)) shouldBe ItemLaunchAction.Details(artist.id)
		val album = folder(BaseItemKind.MUSIC_ALBUM)
		decide(row(album)) shouldBe ItemLaunchAction.TrackList(album.id)
		val playlist = folder(BaseItemKind.PLAYLIST)
		decide(row(playlist)) shouldBe ItemLaunchAction.TrackList(playlist.id)
	}

	test("a season opens the folder browser, a box set the collection browser") {
		val season = folder(BaseItemKind.SEASON)
		decide(row(season)) shouldBe ItemLaunchAction.FolderBrowser(season)
		val boxSet = folder(BaseItemKind.BOX_SET)
		decide(row(boxSet)) shouldBe ItemLaunchAction.CollectionBrowser(boxSet)
	}

	test("another folder opens the library grid with its own display preferences") {
		val folder = item(BaseItemKind.FOLDER, folder = true, displayPreferencesId = "abc")
		decide(row(folder)) shouldBe ItemLaunchAction.LibraryBrowser(folder)
	}

	test("a folder without display preferences id gets its item id as key, exactly as before") {
		val id = UUID.fromString("0f8fad5b-d9cb-469f-a165-70867728950e")
		val folder = item(BaseItemKind.FOLDER, folder = true).copy(id = id)
		val action = decide(row(folder))
		action.shouldBeInstanceOf<ItemLaunchAction.LibraryBrowser>()
		action.item.displayPreferencesId shouldBe "0f8fad5b-d9cb-469f-a165-70867728950e"
		action.item.id shouldBe id
	}

	test("films, episodes and videos open the details or play, intros only before films") {
		val movie = item(BaseItemKind.MOVIE)
		decide(row(movie)) shouldBe ItemLaunchAction.Details(movie.id)
		decide(row(movie, BaseRowItemSelectAction.Play)) shouldBe ItemLaunchAction.Play(movie, allowIntros = true)
		val episode = item(BaseItemKind.EPISODE)
		decide(row(episode, BaseRowItemSelectAction.Play)) shouldBe ItemLaunchAction.Play(episode, allowIntros = false)
		val video = item(BaseItemKind.VIDEO)
		decide(row(video)) shouldBe ItemLaunchAction.Details(video.id)
	}

	test("a photo opens the photo player in the order of its query, outside a query nothing happens") {
		val photo = item(BaseItemKind.PHOTO)
		val grid = LaunchContext(queryType = QueryType.Items, sortBy = ItemSortBy.DATE_CREATED, sortOrder = SortOrder.DESCENDING)
		decide(row(photo), grid) shouldBe ItemLaunchAction.PhotoPlayer(photo.id, ItemSortBy.DATE_CREATED, SortOrder.DESCENDING)
		decide(row(photo), LaunchContext(queryType = QueryType.LatestItems)) shouldBe ItemLaunchAction.PhotoPlayer(photo.id, null, null)
		decide(row(photo), plain) shouldBe ItemLaunchAction.None
	}

	test("the photo player sorts the album like the grid: the chosen field, then the name") {
		PhotoPlayerPage.albumSortFields(ItemSortBy.DATE_CREATED).toList() shouldBe
			listOf(ItemSortBy.DATE_CREATED, ItemSortBy.SORT_NAME)
		PhotoPlayerPage.albumSortFields(ItemSortBy.SORT_NAME).toList() shouldBe listOf(ItemSortBy.SORT_NAME)
	}

	test("a track plays the whole row from the clicked one") {
		val tracks = List(4) { track() }
		val rows = tracks.map { row(it) }
		decide(rows[2], LaunchContext(rows, 2, QueryType.Items)) shouldBe ItemLaunchAction.PlayTracks(tracks, 2)
	}

	test("cards without an item are left out of the tracks, the position counts only the tracks before") {
		val tracks = List(2) { track() }
		val rows = listOf(GridButtonBaseRowItem(GridButton(1, "x")), row(tracks[0]), row(tracks[1]))
		decide(rows[2], LaunchContext(rows, 2)) shouldBe ItemLaunchAction.PlayTracks(tracks, 1)
	}

	test("a track in a mixed folder plays only the tracks, from the clicked one") {
		val tracks = List(3) { track() }
		val rows = listOf(
			row(folder(BaseItemKind.FOLDER)),
			row(tracks[0]),
			row(item(BaseItemKind.VIDEO)),
			row(item(BaseItemKind.PHOTO)),
			row(tracks[1]),
			row(folder(BaseItemKind.MUSIC_ALBUM)),
			row(tracks[2]),
		)
		decide(rows[4], LaunchContext(rows, 4, QueryType.Items)) shouldBe ItemLaunchAction.PlayTracks(tracks, 1)
		decide(rows[1], LaunchContext(rows, 1, QueryType.Items)) shouldBe ItemLaunchAction.PlayTracks(tracks, 0)
		decide(rows[6], LaunchContext(rows, 6, QueryType.Items)) shouldBe ItemLaunchAction.PlayTracks(tracks, 2)
	}

	test("a pure track list plays unchanged from the clicked one") {
		val tracks = List(5) { track() }
		val rows = tracks.map { row(it) }
		tracks.indices.forEach { index ->
			decide(rows[index], LaunchContext(rows, index, QueryType.Items)) shouldBe ItemLaunchAction.PlayTracks(tracks, index)
		}
	}

	test("a context position that points to another card is corrected by the clicked item") {
		val tracks = List(3) { track() }
		val rows = tracks.map { row(it) }
		// A leanback adapter position that also counted a card without an item
		decide(rows[1], LaunchContext(rows, 2)) shouldBe ItemLaunchAction.PlayTracks(tracks, 1)
		decide(rows[1], LaunchContext(rows, -1)) shouldBe ItemLaunchAction.PlayTracks(tracks, 1)
	}

	test("a track that is not part of its context plays alone") {
		val song = track()
		decide(row(song)) shouldBe ItemLaunchAction.PlayTrack(song)
	}

	test("a track in the search results plays alone") {
		val song = track()
		val rows = listOf(row(track()), row(song))
		decide(rows[1], LaunchContext(rows, 1, QueryType.Search)) shouldBe ItemLaunchAction.PlayTrack(song)
	}

	test("the playing entry of the queue opens now playing, another entry plays from there") {
		val playing = track()
		val current = queueRow(playing)
		val audio = AudioState(isPlaying = true, hasQueueItems = true, queueSize = 3, currentItem = playing, currentEntry = current.queueEntry)

		decide(current, LaunchContext(listOf(current), 0, audioQueue = AudioQueue(current.queueEntry, 0)), audio) shouldBe
			ItemLaunchAction.NowPlaying

		val next = queueRow()
		val action = decide(next, LaunchContext(listOf(current, next), 1, audioQueue = AudioQueue(next.queueEntry, 1)), audio)
		action.shouldBeInstanceOf<ItemLaunchAction.PlayFromQueue>()
		action.entry shouldBeSameInstanceAs next.queueEntry
	}

	test("the song that plays, once more later in the queue, plays from there") {
		val playing = track()
		val current = queueRow(playing)
		val again = queueRow(playing)
		val audio = AudioState(hasQueueItems = true, queueSize = 3, currentItem = playing.copy(), currentEntry = current.queueEntry)
		decide(current, LaunchContext(listOf(current, again), 0, audioQueue = AudioQueue(current.queueEntry, 0)), audio) shouldBe
			ItemLaunchAction.NowPlaying
		decide(again, LaunchContext(listOf(current, again), 1, audioQueue = AudioQueue(again.queueEntry, 1)), audio)
			.shouldBeInstanceOf<ItemLaunchAction.PlayFromQueue>().entry shouldBeSameInstanceAs again.queueEntry
	}

	test("a queue entry beyond the queue size or without a queue plays the row") {
		val first = queueRow()
		val second = queueRow()
		val rows = listOf(first, second)
		val beyond = AudioState(hasQueueItems = true, queueSize = 1, currentItem = track())
		decide(second, LaunchContext(rows, 1, audioQueue = AudioQueue(second.queueEntry, 1)), beyond) shouldBe
			ItemLaunchAction.PlayTracks(rows.mapNotNull { it.baseItem }, 1)

		decide(second, LaunchContext(rows, 1, audioQueue = AudioQueue(second.queueEntry, 1)), idle) shouldBe
			ItemLaunchAction.PlayTracks(rows.mapNotNull { it.baseItem }, 1)
	}

	test("a person opens the details, a chapter plays from its mark") {
		val personId = UUID.randomUUID()
		decide(BaseItemPersonBaseRowItem(BaseItemPerson(name = "Anna", id = personId, type = PersonKind.ACTOR))) shouldBe
			ItemLaunchAction.Details(personId)

		val itemId = UUID.randomUUID()
		// 1 min 30.5 s in ticks of 100 ns
		decide(ChapterItemInfoBaseRowItem(ChapterItemInfo(itemId, "Chapter 2", 905_000_000L, null))) shouldBe
			ItemLaunchAction.PlayChapter(itemId, 90_500)
	}

	test("a program opens the channel details or tunes its channel") {
		val channelId = UUID.randomUUID()
		val program = item(BaseItemKind.PROGRAM, channelId = channelId)
		decide(row(program)) shouldBe ItemLaunchAction.ChannelDetails(program.id, channelId, program)
		decide(row(program, BaseRowItemSelectAction.Play)) shouldBe ItemLaunchAction.PlayProgramChannel(channelId)
		decide(row(item(BaseItemKind.PROGRAM))) shouldBe ItemLaunchAction.None
	}

	test("a channel tunes in, a recording opens the details or plays") {
		val channel = item(BaseItemKind.TV_CHANNEL)
		decide(row(channel)) shouldBe ItemLaunchAction.TuneChannel(channel.id)
		decide(row(channel, BaseRowItemSelectAction.Play)) shouldBe ItemLaunchAction.TuneChannel(channel.id)
		val recording = item(BaseItemKind.RECORDING)
		decide(row(recording)) shouldBe ItemLaunchAction.Details(recording.id)
		decide(row(recording, BaseRowItemSelectAction.Play)) shouldBe ItemLaunchAction.PlayRecording(recording.id)
	}

	test("a series timer opens its details") {
		val id = UUID.randomUUID()
		val timer = SeriesTimerInfoDto(id = id.toString(), name = "News")
		decide(SeriesTimerInfoDtoBaseRowItem(timer)) shouldBe ItemLaunchAction.SeriesTimerDetails(id, timer)
		decide(SeriesTimerInfoDtoBaseRowItem(SeriesTimerInfoDto(id = "not an id"))) shouldBe ItemLaunchAction.None
	}

	test("the live TV buttons open guide, recordings, series recordings and schedule") {
		fun button(id: Int) = decide(GridButtonBaseRowItem(GridButton(id, "x")))
		button(LiveTvOption.LIVE_TV_GUIDE_OPTION_ID) shouldBe ItemLaunchAction.LiveTvGuide
		button(LiveTvOption.LIVE_TV_RECORDINGS_OPTION_ID) shouldBe ItemLaunchAction.LiveTvRecordings
		button(LiveTvOption.LIVE_TV_SERIES_OPTION_ID) shouldBe ItemLaunchAction.LiveTvSeriesRecordings
		button(LiveTvOption.LIVE_TV_SCHEDULE_OPTION_ID) shouldBe ItemLaunchAction.LiveTvSchedule
		button(1) shouldBe ItemLaunchAction.None
	}
})
