package org.jellyfin.androidtv.ui.tv

import androidx.lifecycle.viewModelScope
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.repository.PlaylistChoice
import org.jellyfin.androidtv.data.repository.PlaylistRepository
import org.jellyfin.androidtv.ui.tv.details.DETAIL_RETURN_DELAY_MS
import org.jellyfin.androidtv.ui.tv.tracks.TrackListArguments
import org.jellyfin.androidtv.ui.tv.tracks.TrackListEvent
import org.jellyfin.androidtv.ui.tv.tracks.TrackListServer
import org.jellyfin.androidtv.ui.tv.tracks.TrackListViewModel
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import java.io.IOException
import java.time.Instant
import java.util.UUID

private class FakeTrackServer(var list: BaseItemDto, var tracks: List<BaseItemDto>) : TrackListServer {
	val requests = mutableListOf<String>()
	var failItem = false
	var failTracks = false
	var wait: CompletableDeferred<Unit>? = null

	private fun ask(what: String, fail: Boolean) {
		requests += what
		if (fail) throw IOException(what)
	}

	override suspend fun item(id: UUID): BaseItemDto {
		ask("item", failItem)
		return (tracks + list).first { it.id == id }
	}

	override suspend fun tracks(list: BaseItemDto): List<BaseItemDto> {
		wait?.await()
		ask("tracks", failTracks)
		return tracks
	}

	override suspend fun favoriteSongs(parent: UUID): List<BaseItemDto> {
		ask("favorites", failTracks)
		return tracks
	}

	override suspend fun setFavorite(id: UUID, favorite: Boolean) = detailUserData(favorite = favorite).also { ask("favorite $favorite", failItem) }
}

private class FakePlaylists : PlaylistRepository {
	val requests = mutableListOf<String>()
	var fail = false

	private fun ask(what: String) {
		requests += what
		if (fail) throw IOException(what)
	}

	override suspend fun editable() = emptyList<PlaylistChoice>()
	override suspend fun canEdit(playlist: UUID) = true
	override suspend fun add(playlist: UUID, item: UUID) = Unit
	override suspend fun create(name: String, item: UUID) = Unit
	override suspend fun remove(playlist: UUID, entry: String) = ask("remove $entry")
	override suspend fun move(playlist: UUID, entry: String, index: Int) = ask("move $entry $index")
}

@OptIn(ExperimentalCoroutinesApi::class)
class TrackListViewModelTests : FunSpec({
	class Page(val scope: TestScope, val server: FakeTrackServer, arguments: TrackListArguments) {
		val refresh = DataRefreshService()
		val playlists = FakePlaylists()
		val now: Instant get() = Instant.ofEpochMilli(scope.testScheduler.currentTime)
		val model = TrackListViewModel(arguments, server, playlists, refresh, { detailItem(BaseItemKind.FOLDER, "Favoriten", it) }, now = { now })
		val events = mutableListOf<TrackListEvent>()
		val state get() = requireNotNull(model.state.value)
		val names get() = state.tracks.map { it.item.name }

		init {
			model.viewModelScope.launch { model.events.collect { events += it } }
			settle()
		}

		fun settle(ms: Long = 100) {
			scope.testScheduler.advanceTimeBy(ms)
			scope.testScheduler.runCurrent()
		}

		fun comeBack() {
			model.onResumed()
			settle(DETAIL_RETURN_DELAY_MS + 100)
		}
	}

	val songs = listOf("Eins", "Zwei", "Drei").map { detailItem(BaseItemKind.AUDIO, it, userData = detailUserData(favorite = true)).copy(mediaType = MediaType.AUDIO) }
	val videos = listOf("Film", "Folge").map { detailItem(BaseItemKind.MOVIE, it).copy(mediaType = MediaType.VIDEO) }

	fun page(
		tracks: List<BaseItemDto> = songs,
		list: BaseItemDto = detailItem(BaseItemKind.MUSIC_ALBUM),
		favorites: Boolean = false,
		prepare: FakeTrackServer.() -> Unit = {},
		block: Page.() -> Unit,
	) = runTest {
		Dispatchers.setMain(StandardTestDispatcher(testScheduler))
		val server = FakeTrackServer(list, tracks).apply(prepare)
		val page = Page(this, server, if (favorites) TrackListArguments(null, list.id) else TrackListArguments(list.id))
		try {
			page.block()
		} finally {
			page.model.viewModelScope.cancel()
			Dispatchers.resetMain()
		}
	}

	test("the header is there before the titles, and an early PLAY waits for them") {
		val wait = CompletableDeferred<Unit>()
		page(prepare = { this.wait = wait }) {
			state.loaded shouldBe false
			model.play()
			model.play()
			settle()
			events.shouldBeEmpty()
			wait.complete(Unit)
			settle()
			names shouldContainExactly listOf("Eins", "Zwei", "Drei")
			events shouldContainExactly listOf(TrackListEvent.Play(songs, 0, false))
		}
	}

	test("a line is moved on the server once, where it was dropped") {
		val tracks = songs.mapIndexed { index, song -> song.copy(playlistItemId = "$index") }
		page(tracks = tracks, list = detailItem(BaseItemKind.PLAYLIST)) {
			settle()
			state.editable shouldBe true
			model.startMove(state.tracks[0])
			model.moveBy(1)
			model.moveBy(1)
			names shouldContainExactly listOf("Zwei", "Drei", "Eins")
			model.cancelMove()
			names shouldContainExactly listOf("Eins", "Zwei", "Drei")

			model.startMove(state.tracks[0])
			model.dropMoved()
			settle()
			playlists.requests.shouldBeEmpty()

			model.startMove(state.tracks[2])
			model.moveBy(-1)
			model.dropMoved()
			settle()
			playlists.requests shouldContainExactly listOf("move 2 1")
			names shouldContainExactly listOf("Eins", "Drei", "Zwei")
		}
	}

	test("what the server refuses to change is shown as it was") {
		val tracks = songs.mapIndexed { index, song -> song.copy(playlistItemId = "$index") }
		page(tracks = tracks, list = detailItem(BaseItemKind.PLAYLIST)) {
			settle()
			playlists.fail = true
			model.startMove(state.tracks[0])
			model.moveBy(1)
			model.dropMoved()
			settle()
			names shouldContainExactly listOf("Eins", "Zwei", "Drei")
			events shouldContainExactly listOf(TrackListEvent.Message(R.string.playlist_change_failed))

			playlists.fail = false
			model.remove(state.tracks[1])
			settle()
			names shouldContainExactly listOf("Eins", "Drei")
		}
	}

	test("a playlist goes on where the user stopped, an album starts at the beginning") {
		val seen = videos.first().copy(userData = detailUserData(played = true))
		page(tracks = listOf(seen, videos.last()), list = detailItem(BaseItemKind.PLAYLIST)) {
			settle()
			model.resume()
			settle()
			events.last() shouldBe TrackListEvent.Play(listOf(seen, videos.last()), 1, false)
		}
		page {
			settle()
			model.resume()
			settle()
			events.last() shouldBe TrackListEvent.Play(songs, 0, false)
		}
	}

	test("a list that cannot be loaded says so and leads back") {
		page(prepare = { failItem = true }) {
			model.state.value.shouldBeNull()
			events shouldContainExactly listOf(TrackListEvent.Message(R.string.title_load_failed), TrackListEvent.Leave)
		}
	}

	test("titles that cannot be loaded are said so and asked for again on the way back") {
		page(prepare = { failTracks = true }) {
			state.loaded shouldBe true
			events shouldContainExactly listOf(TrackListEvent.Message(R.string.server_connection_failed))
			model.play()
			settle()
			events.last() shouldBe TrackListEvent.Message(R.string.msg_no_playable_items)
			server.failTracks = false
			comeBack()
			names.size shouldBe 3
		}
	}

	test("a playlist of videos is loaded again after a playback, only then") {
		page(tracks = videos, list = detailItem(BaseItemKind.PLAYLIST)) {
			settle(60_000)
			server.requests.clear()
			comeBack()
			server.requests.shouldBeEmpty()
			refresh.lastPlayback = now
			comeBack()
			server.requests shouldContainExactly listOf("tracks")
			comeBack()
			server.requests shouldContainExactly listOf("tracks")
		}
	}

	test("songs stay as they are after a playback") {
		page(favorites = true) {
			state.isFavorites shouldBe true
			settle(60_000)
			refresh.lastPlayback = now
			server.requests.clear()
			comeBack()
			server.requests.shouldBeEmpty()
			names.size shouldBe 3
		}
	}

	test("the backdrop is that of the list, else that of a title, and stays") {
		page(list = detailItem(BaseItemKind.MUSIC_ALBUM).copy(backdropImageTags = listOf("a"))) { state.backdrop?.id shouldBe server.list.id }
		page {
			val backdrop = state.backdrop?.id
			songs.any { it.id == backdrop } shouldBe true
			model.onItemChanged(songs[0].id)
			settle()
			state.backdrop?.id shouldBe backdrop
		}
	}

	test("a changed title is shown anew; one that is no favorite any longer leaves the favorite songs") {
		val changed = songs[1].copy(userData = detailUserData())
		page(prepare = { this.tracks = listOf(songs[0], changed, songs[2]) }) {
			model.onItemChanged(changed.id)
			settle()
			state.tracks[1].item shouldBe changed
		}
		page(favorites = true, prepare = { this.tracks = listOf(songs[0], changed, songs[2]) }) {
			model.onItemChanged(changed.id)
			settle()
			names shouldContainExactly listOf("Eins", "Drei")
			model.onItemChanged(UUID.randomUUID())
			settle()
			names.size shouldBe 2
		}
	}

	test("the heart of the list") {
		page {
			model.toggleFavorite()
			settle()
			state.item.userData?.isFavorite shouldBe true
			(refresh.lastFavoriteUpdate != null) shouldBe true
			events.shouldBeEmpty()
			server.failItem = true
			model.toggleFavorite()
			settle()
			state.item.userData?.isFavorite shouldBe true
			events shouldContainExactly listOf(TrackListEvent.Message(R.string.favorite_change_failed))
		}
	}

	test("playing from a line on, shuffled, and adding to the queue") {
		page {
			model.play(2)
			settle()
			model.play(shuffle = true)
			settle()
			model.queue()
			settle()
			events shouldContainExactly listOf(TrackListEvent.Play(songs, 2, false), TrackListEvent.Play(songs, 0, true), TrackListEvent.Queue(songs))
		}
	}

	test("what was pressed before the titles came does not start the player after the page was left") {
		val wait = CompletableDeferred<Unit>()
		page(prepare = { this.wait = wait }) {
			model.play()
			settle()
			model.onPaused()
			wait.complete(Unit)
			settle()
			names.size shouldBe 3
			events.shouldBeEmpty()
		}
	}
})
