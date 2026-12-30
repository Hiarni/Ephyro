package org.jellyfin.androidtv.ui.itemhandling

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.AddToPlaylist
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.AddToQueue
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.AddToWatchlist
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.ClearQueue
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.GoToNowPlaying
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.InstantMix
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.MarkFavorite
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.MarkPlayed
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.Play
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.PlayFirstUnwatched
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.PlayFromHere
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.PlayShuffle
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.PlayShuffleUnwatched
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.RemoveFromQueue
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.RemoveFromResume
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.ShuffleQueue
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.RemoveFromWatchlist
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.UnmarkFavorite
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction.UnmarkPlayed
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.folder
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.item
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.queueRow
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.row
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.track
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.userData
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType

class ItemMenuModelTests : FunSpec({
	fun actions(item: BaseItemDto) = ItemMenuModel.itemMenu(item, item.userData).map { it.action }

	test("a movie offers play, mark played and favorite") {
		val movie = item(BaseItemKind.MOVIE)
		ItemMenuModel.itemMenu(movie, movie.userData) shouldBe listOf(
			ItemMenuEntry(Play, R.string.lbl_play),
			ItemMenuEntry(MarkPlayed, R.string.lbl_mark_played),
			ItemMenuEntry(MarkFavorite, R.string.lbl_add_favorite),
			ItemMenuEntry(AddToWatchlist, R.string.watchlist_add),
			ItemMenuEntry(AddToPlaylist, R.string.playlist_add),
		)
	}

	test("a film or episode that was started can leave continue watching, folders and songs never") {
		val started = userData().copy(playbackPositionTicks = 5L)
		actions(item(BaseItemKind.MOVIE, userData = started)) shouldContain RemoveFromResume
		actions(item(BaseItemKind.EPISODE, userData = started.copy(played = true))) shouldContain RemoveFromResume
		actions(item(BaseItemKind.MOVIE)) shouldNotContain RemoveFromResume
		actions(folder(BaseItemKind.SERIES).copy(userData = started)) shouldNotContain RemoveFromResume
		actions(track().copy(userData = started)) shouldNotContain RemoveFromResume
	}

	test("only films and series can be on the watchlist, seen ones only leave it") {
		fun watchlist(type: BaseItemKind, marked: Boolean = false, played: Boolean = false) =
			actions(item(type, userData = userData(played = played).copy(likes = true.takeIf { marked })))
				.filter { it == AddToWatchlist || it == RemoveFromWatchlist }
		watchlist(BaseItemKind.SERIES) shouldBe listOf(AddToWatchlist)
		watchlist(BaseItemKind.MOVIE, marked = true) shouldBe listOf(RemoveFromWatchlist)
		watchlist(BaseItemKind.MOVIE, played = true) shouldBe emptyList()
		watchlist(BaseItemKind.MOVIE, marked = true, played = true) shouldBe listOf(RemoveFromWatchlist)
		watchlist(BaseItemKind.EPISODE) shouldBe emptyList()
		watchlist(BaseItemKind.BOX_SET) shouldBe emptyList()
	}

	test("a played favorite offers to undo both") {
		val episode = item(BaseItemKind.EPISODE, userData = userData(favorite = true, played = true))
		ItemMenuModel.itemMenu(episode, episode.userData) shouldBe listOf(
			ItemMenuEntry(Play, R.string.lbl_play),
			ItemMenuEntry(UnmarkPlayed, R.string.lbl_mark_unplayed),
			ItemMenuEntry(UnmarkFavorite, R.string.lbl_remove_favorite),
			ItemMenuEntry(AddToPlaylist, R.string.playlist_add),
		)
	}

	test("without user data there is mark played but no favorite entry") {
		actions(item(BaseItemKind.VIDEO, userData = null)) shouldBe listOf(Play, MarkPlayed, AddToPlaylist)
	}

	test("an item that cannot be played has no play entries") {
		actions(item(BaseItemKind.MOVIE, isPlaceHolder = true)) shouldBe listOf(MarkPlayed, MarkFavorite, AddToWatchlist)
		// A folder without children cannot be played either
		actions(item(BaseItemKind.SERIES, folder = true, children = 0)) shouldBe listOf(MarkPlayed, MarkFavorite, AddToWatchlist)
	}

	test("a series with unplayed episodes starts with first unwatched and offers shuffle") {
		val series = folder(BaseItemKind.SERIES, userData = userData(unplayed = 4).copy(playedPercentage = 0.0))
		ItemMenuModel.itemMenu(series, series.userData) shouldBe listOf(
			ItemMenuEntry(PlayFirstUnwatched, R.string.lbl_play_first_unwatched),
			ItemMenuEntry(Play, R.string.lbl_play_all),
			ItemMenuEntry(PlayShuffle, R.string.lbl_shuffle_all),
			ItemMenuEntry(MarkPlayed, R.string.lbl_mark_played),
			ItemMenuEntry(MarkFavorite, R.string.lbl_add_favorite),
			ItemMenuEntry(AddToWatchlist, R.string.watchlist_add),
			ItemMenuEntry(AddToPlaylist, R.string.playlist_add),
		)
	}

	test("a series that was started offers to shuffle only what is left") {
		val started = folder(BaseItemKind.SERIES, userData = userData(unplayed = 4).copy(playedPercentage = 60.0))
		actions(started).take(4) shouldBe listOf(PlayFirstUnwatched, Play, PlayShuffle, PlayShuffleUnwatched)
		ItemMenuModel.playMenu(started, isMusic = false).last().action shouldBe PlayShuffleUnwatched
		// Older servers do not say in lists how much was watched
		actions(folder(BaseItemKind.SERIES, userData = userData(unplayed = 4))) shouldContain PlayShuffleUnwatched
	}

	test("first unwatched needs an unplayed count above zero") {
		actions(folder(BaseItemKind.SEASON, userData = userData(unplayed = 0))) shouldNotContain PlayFirstUnwatched
		actions(folder(BaseItemKind.SEASON, userData = userData(unplayed = null))) shouldNotContain PlayFirstUnwatched
		actions(folder(BaseItemKind.SEASON, userData = null)) shouldNotContain PlayFirstUnwatched
		actions(folder(BaseItemKind.BOX_SET, userData = userData(unplayed = 1))) shouldContain PlayFirstUnwatched
	}

	test("an album offers queue and instant mix instead of played, never first unwatched") {
		actions(folder(BaseItemKind.MUSIC_ALBUM, userData = userData(unplayed = 5))) shouldBe
			listOf(Play, PlayShuffle, AddToQueue, InstantMix, MarkFavorite, AddToPlaylist)
		actions(folder(BaseItemKind.MUSIC_ARTIST, userData = userData(unplayed = 5))) shouldBe
			listOf(Play, PlayShuffle, AddToQueue, InstantMix, MarkFavorite)
	}

	test("a track offers play, queue and instant mix") {
		actions(track()) shouldBe listOf(Play, AddToQueue, InstantMix, MarkFavorite, AddToPlaylist)
	}

	test("a music playlist has no instant mix, a video playlist is no music") {
		actions(folder(BaseItemKind.PLAYLIST, MediaType.AUDIO, userData(unplayed = 2))) shouldBe
			listOf(Play, PlayShuffle, AddToQueue, MarkFavorite)
		actions(folder(BaseItemKind.PLAYLIST, MediaType.VIDEO, userData(unplayed = 2).copy(playedPercentage = 0.0))) shouldBe
			listOf(Play, PlayShuffle, MarkPlayed, MarkFavorite)
	}

	test("the user data passed in decides played and favorite") {
		val movie = item(BaseItemKind.MOVIE)
		ItemMenuModel.itemMenu(movie, userData(favorite = true, played = true)).map { it.action } shouldBe
			listOf(Play, UnmarkPlayed, UnmarkFavorite, AddToPlaylist)
	}

	test("the play menu of a series starts with first unwatched") {
		ItemMenuModel.playMenu(folder(BaseItemKind.SERIES), isMusic = false) shouldBe listOf(
			ItemMenuEntry(PlayFirstUnwatched, R.string.lbl_play_first_unwatched),
			ItemMenuEntry(Play, R.string.lbl_play_all),
			ItemMenuEntry(PlayShuffle, R.string.lbl_shuffle_all),
		)
	}

	test("the music play menu ends with add to queue, a playlist never offers first unwatched") {
		ItemMenuModel.playMenu(folder(BaseItemKind.MUSIC_ALBUM), isMusic = true) shouldBe listOf(
			ItemMenuEntry(Play, R.string.lbl_play_all),
			ItemMenuEntry(PlayShuffle, R.string.lbl_shuffle_all),
			ItemMenuEntry(AddToQueue, R.string.lbl_add_to_queue),
		)
		ItemMenuModel.playMenu(folder(BaseItemKind.PLAYLIST), isMusic = false).map { it.action } shouldBe listOf(Play, PlayShuffle)
	}

	test("a queue entry that is not playing offers the full queue menu") {
		val entry = queueRow()
		val audio = AudioState(hasQueueItems = true, queueSize = 5, currentItem = track())
		ItemMenuModel.menu(entry, entry.baseItem?.userData, audio) shouldBe listOf(
			ItemMenuEntry(PlayFromHere, R.string.lbl_play_from_here),
			ItemMenuEntry(GoToNowPlaying, R.string.lbl_goto_now_playing),
			ItemMenuEntry(ShuffleQueue, R.string.lbl_shuffle_queue),
			ItemMenuEntry(MarkFavorite, R.string.lbl_add_favorite),
			ItemMenuEntry(RemoveFromQueue, R.string.lbl_remove_from_queue),
			ItemMenuEntry(ClearQueue, R.string.lbl_clear_queue),
		)
	}

	test("the playing entry has no play from here, decided by instance like the old Java code") {
		val playing = track()
		val entry = queueRow(playing)
		ItemMenuModel.menu(entry, null, AudioState(hasQueueItems = true, queueSize = 2, currentItem = playing))
			.map { it.action } shouldBe listOf(GoToNowPlaying, ShuffleQueue, RemoveFromQueue, ClearQueue)

		// An equal copy of the playing item is another instance: it still offers play from here
		ItemMenuModel.menu(entry, null, AudioState(hasQueueItems = true, queueSize = 2, currentItem = playing.copy()))
			.map { it.action } shouldContain PlayFromHere
	}

	test("shuffle needs two entries, clear needs a queue") {
		val entry = queueRow()
		ItemMenuModel.menu(entry, null, AudioState(hasQueueItems = false, queueSize = 1)).map { it.action } shouldBe
			listOf(PlayFromHere, GoToNowPlaying, RemoveFromQueue)
	}

	test("a queue entry shows the favorite state of the user data") {
		val entry = queueRow()
		ItemMenuModel.menu(entry, userData(favorite = true), AudioState()).map { it.action } shouldContain UnmarkFavorite
	}

	test("other cards get the item menu, cards without an item none") {
		val movie = item(BaseItemKind.MOVIE)
		ItemMenuModel.menu(row(movie), movie.userData, AudioState()).map { it.action } shouldBe
			listOf(Play, MarkPlayed, MarkFavorite, AddToWatchlist, AddToPlaylist)
		ItemMenuModel.menu(GridButtonBaseRowItem(GridButton(1, "x")), null, AudioState()) shouldBe emptyList()
	}
})
