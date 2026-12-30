package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeUnique
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction
import org.jellyfin.androidtv.ui.tv.details.DetailAction
import org.jellyfin.androidtv.ui.tv.tracks.TrackListActions
import org.jellyfin.androidtv.ui.tv.tracks.TrackListState
import org.jellyfin.androidtv.ui.tv.tracks.TrackText
import org.jellyfin.androidtv.ui.tv.tracks.movedTrack
import org.jellyfin.androidtv.ui.tv.tracks.playingTrack
import org.jellyfin.androidtv.ui.tv.tracks.trackScrollDistance
import org.jellyfin.androidtv.ui.tv.tracks.tracksOf
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.NameGuidPair
import java.util.UUID
import org.jellyfin.androidtv.ui.tv.details.ResumeLabel
import org.jellyfin.sdk.model.api.BaseItemDto

class TrackListTests : FunSpec({
	val song = detailItem(BaseItemKind.AUDIO, "Lied").copy(mediaType = MediaType.AUDIO)
	val episode = detailItem(BaseItemKind.EPISODE, "Der Anfang", userData = detailUserData(played = true))
		.copy(mediaType = MediaType.VIDEO, seriesName = "Serie")
	val album = detailItem(BaseItemKind.MUSIC_ALBUM).copy(
		isFolder = true,
		childCount = 3,
		albumArtists = listOf(NameGuidPair("Band", UUID.randomUUID())),
	)
	fun actions(state: TrackListState, hasQueue: Boolean = false) = TrackListActions.buttons(state, hasQueue).map { it.action }

	test("a title that is on a playlist twice has two lines, with the same keys after a reload") {
		val tracks = tracksOf(listOf(song, episode, song))
		tracks.map { it.key }.shouldBeUnique()
		tracksOf(listOf(song, episode, song)).map { it.key } shouldBe tracks.map { it.key }
	}

	test("a song that is in the list twice plays in one line: the one it is in the queue, shuffled the first") {
		val tracks = tracksOf(listOf(song, episode, song))
		playingTrack(tracks, song.id, 2) shouldBe tracks[2]
		playingTrack(tracks, song.id, 0) shouldBe tracks[0]
		playingTrack(tracks, song.id, 1) shouldBe tracks[0]
		playingTrack(tracks, song.id, 9) shouldBe tracks[0]
		playingTrack(tracks, UUID.randomUUID(), 0) shouldBe null
		playingTrack(tracks, null, 0) shouldBe null
	}

	test("an album has all its buttons, adding to the queue comes first when there is one") {
		val rest = arrayOf(DetailAction.PLAY, DetailAction.SHUFFLE, DetailAction.INSTANT_MIX, DetailAction.FAVORITE, DetailAction.OPEN_ARTIST)
		actions(TrackListState(album)).shouldContainExactly(*rest)
		actions(TrackListState(album), hasQueue = true).shouldContainExactly(DetailAction.QUEUE, *rest)
	}

	test("an empty album offers nothing to play") {
		actions(TrackListState(album.copy(childCount = 0))).shouldContainExactly(
			DetailAction.INSTANT_MIX, DetailAction.FAVORITE, DetailAction.OPEN_ARTIST,
		)
	}

	test("a playlist, and one whose folder flag is missing") {
		val playlist = detailItem(BaseItemKind.PLAYLIST).copy(isFolder = true, childCount = 2)
		actions(TrackListState(playlist), hasQueue = true).shouldContainExactly(DetailAction.PLAY, DetailAction.SHUFFLE, DetailAction.FAVORITE)
		val buttons = TrackListActions.buttons(TrackListState(playlist.copy(isFolder = null, userData = detailUserData(favorite = true))), false)
		buttons.map { it.action }.shouldContainExactly(DetailAction.PLAY, DetailAction.FAVORITE)
		buttons.first().text shouldBe R.string.lbl_play
		buttons.last().active shouldBe true
	}

	test("a playlist goes on with its first title that was not watched") {
		val playlist = detailItem(BaseItemKind.PLAYLIST).copy(isFolder = true, childCount = 60)
		val film = detailItem(BaseItemKind.MOVIE).copy(mediaType = MediaType.VIDEO)
		fun state(vararg items: BaseItemDto, list: BaseItemDto = playlist) = TrackListState(list, tracks = tracksOf(items.toList()))
		TrackListActions.resumeIndex(state(episode, song, film)) shouldBe 2
		TrackListActions.buttons(state(episode, film), false).first().resume shouldBe ResumeLabel.Title(2, 60)
		TrackListActions.watchedCount(state(episode, film)) shouldBe 1

		// Nothing seen yet, everything seen, only music, an album
		TrackListActions.resumeIndex(state(film, film)) shouldBe null
		TrackListActions.resumeIndex(state(episode, episode)) shouldBe null
		TrackListActions.resumeIndex(state(song)) shouldBe null
		TrackListActions.resumeIndex(state(episode, film, list = album)) shouldBe null
		TrackListActions.watchedCount(state(film)) shouldBe null
		// Started in the first one
		TrackListActions.resumeIndex(state(film.copy(userData = detailUserData(minutes = 5)), film)) shouldBe 0
	}

	test("only a playlist with films and episodes of both kinds offers to shuffle the unwatched ones") {
		val playlist = detailItem(BaseItemKind.PLAYLIST).copy(isFolder = true, childCount = 2)
		val film = detailItem(BaseItemKind.MOVIE).copy(mediaType = MediaType.VIDEO)
		TrackListActions.canShuffleUnwatched(TrackListState(playlist, tracks = tracksOf(listOf(episode, film)))) shouldBe true
		TrackListActions.canShuffleUnwatched(TrackListState(playlist, tracks = tracksOf(listOf(episode, song)))) shouldBe false
		TrackListActions.canShuffleUnwatched(TrackListState(playlist, tracks = tracksOf(listOf(film, song)))) shouldBe false
	}

	test("the favorite songs can only be played") {
		actions(TrackListState(detailItem(BaseItemKind.FOLDER, userData = null), isFavorites = true), hasQueue = true)
			.shouldContainExactly(DetailAction.PLAY, DetailAction.SHUFFLE)
	}

	test("the menu of a song and of an episode") {
		TrackListActions.menu(song).map { it.action }.shouldContainExactly(
			ItemMenuAction.PlayFromHere, ItemMenuAction.Play, ItemMenuAction.AddToQueue, ItemMenuAction.InstantMix, ItemMenuAction.MarkFavorite,
			ItemMenuAction.AddToPlaylist,
		)
		TrackListActions.menu(episode).map { it.action }.shouldContainExactly(
			ItemMenuAction.Open, ItemMenuAction.PlayFromHere, ItemMenuAction.Play, ItemMenuAction.UnmarkPlayed, ItemMenuAction.MarkFavorite,
			ItemMenuAction.AddToPlaylist,
		)
		TrackListActions.menu(song.copy(userData = null)).map { it.action }.last() shouldBe ItemMenuAction.AddToPlaylist
	}

	test("only a playlist of one's own can be changed, and only a title that is on it once can be moved") {
		val once = song.copy(playlistItemId = "a")
		val twice = episode.copy(playlistItemId = "b")
		val state = TrackListState(song.copy(type = BaseItemKind.PLAYLIST), tracks = tracksOf(listOf(once, twice, twice)), editable = true)
		fun edits(state: TrackListState, index: Int) = TrackListActions.menu(state, state.tracks[index]).map { it.action }
			.filter { it == ItemMenuAction.MoveInPlaylist || it == ItemMenuAction.RemoveFromPlaylist }
		edits(state, 0) shouldContainExactly listOf(ItemMenuAction.MoveInPlaylist, ItemMenuAction.RemoveFromPlaylist)
		edits(state, 1) shouldContainExactly listOf(ItemMenuAction.RemoveFromPlaylist)
		edits(state.copy(editable = false), 0) shouldContainExactly emptyList()
	}

	test("a moved line stops at both ends of the list") {
		val tracks = tracksOf(listOf(song, episode, song))
		val key = tracks[1].key
		fun order(by: Int) = movedTrack(tracks, key, by).indexOfFirst { it.key == key }
		order(-1) shouldBe 0
		order(5) shouldBe 2
		movedTrack(tracks, "unknown", 1) shouldBe tracks
	}

	test("a song says who plays it") {
		TrackText.of(song.copy(artists = listOf("Eins", "Zwei"), albumArtist = "Drei")) { null } shouldBe TrackText("Lied", "Eins", false)
		TrackText.of(song.copy(artists = emptyList(), albumArtist = "Drei")) { null } shouldBe TrackText("Lied", "Drei", false)
		TrackText.of(song) { null } shouldBe TrackText("Lied", null, false)
	}

	test("an episode says which one it is, a film its name, both whether they were watched") {
		TrackText.of(episode) { "Serie S1 E1" } shouldBe TrackText("Serie S1 E1", "Der Anfang", true)
		TrackText.of(detailItem(BaseItemKind.MOVIE, "Film").copy(mediaType = MediaType.VIDEO)) { "nie" } shouldBe TrackText("Film", null, false)
	}

	test("the list only scrolls for a line that leaves the middle of the screen") {
		trackScrollDistance(offset = 300f, height = 1000f) shouldBe 0f
		trackScrollDistance(offset = 700f, height = 1000f) shouldBe 100f
		trackScrollDistance(offset = 100f, height = 1000f) shouldBe -150f
	}
})
