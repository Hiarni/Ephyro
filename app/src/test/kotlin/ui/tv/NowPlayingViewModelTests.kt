package org.jellyfin.androidtv.ui.tv

import androidx.lifecycle.viewModelScope
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.Dispatchers
import org.jellyfin.androidtv.ui.itemhandling.AudioQueueBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.userData
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.tv.card.CardModel
import org.jellyfin.androidtv.ui.tv.library.LibraryItemLoader
import org.jellyfin.androidtv.ui.tv.music.NOW_PLAYING_LEAVE_DELAY_MS
import org.jellyfin.androidtv.ui.tv.music.NowPlayingAction
import org.jellyfin.androidtv.ui.tv.music.NowPlayingState
import org.jellyfin.androidtv.ui.tv.music.NowPlayingTimes
import org.jellyfin.androidtv.ui.tv.music.NowPlayingViewModel
import org.jellyfin.androidtv.ui.tv.rows.RowEntry
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.NameGuidPair
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private fun song(name: String, id: UUID = UUID.randomUUID()) =
	BaseItemDto(id = id, type = BaseItemKind.AUDIO, mediaType = MediaType.AUDIO, name = name, userData = userData(favorite = false, played = false))

private fun track(item: BaseItemDto) = AudioQueueBaseRowItem(QueueEntry().apply { baseItem = item })

private fun card(row: BaseRowItem, key: String) = RowEntry(row, CardModel(key, row.itemId, null, null, null, null, 0f, 0f, 0))

@OptIn(ExperimentalCoroutinesApi::class)
class NowPlayingViewModelTests : FunSpec({
	class Player {
		var item: BaseItemDto? = song("One")
		var next = true
		val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
		val tracks = MutableStateFlow<List<BaseRowItem>>(emptyList())
		var loader = LibraryItemLoader { id -> song("One", id) }
		val manager = mockk<MediaManager> {
			every { currentAudioItem } answers { item }
			every { currentAudioQueueDisplayPosition } returns "2"
			every { currentAudioQueueDisplaySize } returns "12"
			every { currentAudioQueueSize } returns 12
			every { isPlayingAudio } returns true
			every { isRepeatMode } returns false
			every { isShuffleMode } returns false
			every { hasPrevAudioItem() } returns true
			every { hasNextAudioItem() } answers { next }
		}
	}

	fun page(block: suspend TestScope.(Player, NowPlayingViewModel) -> Unit) = runTest {
		val dispatcher = StandardTestDispatcher(testScheduler)
		Dispatchers.setMain(dispatcher)
		val player = Player()
		val model = NowPlayingViewModel(player.manager, player.changes, player.tracks, { player.loader.load(it) }, dispatcher)
		try {
			testScheduler.runCurrent()
			block(player, model)
		} finally {
			model.viewModelScope.cancel()
			testScheduler.runCurrent()
			Dispatchers.resetMain()
		}
	}

	fun state(item: BaseItemDto, next: Boolean = true, size: Int = 12) = NowPlayingState(
		item = item, position = "1", size = "$size", playing = true, repeat = false, shuffle = false,
		hasPrevious = false, hasNext = next, canShuffle = size > 1,
	)

	test("The state is there at once and follows the player") {
		page { player, model ->
			model.state.value.shouldNotBeNull().item.name shouldBe "One"

			player.item = song("Two")
			player.next = false
			player.changes.emit(Unit)
			testScheduler.runCurrent()

			model.state.value.shouldNotBeNull().item.name shouldBe "Two"
			model.state.value.shouldNotBeNull().hasNext shouldBe false
		}
	}

	test("The page leaves when the music is over, but not while other music starts") {
		page { player, model ->
			var ended = 0
			backgroundScope.launch { model.ended.collect { ended++ } }
			testScheduler.runCurrent()

			player.item = null
			player.changes.emit(Unit)
			advanceTimeBy(NOW_PLAYING_LEAVE_DELAY_MS / 2)
			player.item = song("Two")
			player.changes.emit(Unit)
			advanceTimeBy(NOW_PLAYING_LEAVE_DELAY_MS * 2)
			ended shouldBe 0

			player.item = null
			player.changes.emit(Unit)
			advanceTimeBy(NOW_PLAYING_LEAVE_DELAY_MS + 1)
			ended shouldBe 1
		}
	}

	test("Only the buttons that can do something are enabled") {
		state(song("Alone"), next = false, size = 1).enabled.shouldContainExactly(
			NowPlayingAction.REWIND, NowPlayingAction.PLAY, NowPlayingAction.FAST_FORWARD, NowPlayingAction.REPEAT,
		)
		val inAlbum = song("Song").copy(albumId = UUID.randomUUID(), albumArtists = listOf(NameGuidPair("Band", UUID.randomUUID())))
		state(inAlbum).enabled shouldBe NowPlayingAction.entries - NowPlayingAction.PREVIOUS
	}

	test("The artist of the track comes before the one of the album") {
		state(song("a").copy(artists = listOf("Guest", "Band"), albumArtist = "Band")).artist shouldBe "Guest"
		state(song("a").copy(artists = emptyList(), albumArtist = "Band")).artist shouldBe "Band"
		state(song("a")).artist shouldBe ""
		state(song("a").copy(genres = listOf("Rock", "Folk"))).genres shouldBe "Rock / Folk"
	}

	test("Both times add up and change together") {
		NowPlayingTimes.of(61_900.milliseconds, 125.seconds) shouldBe NowPlayingTimes("1:01", "-1:04")
		NowPlayingTimes.of(Duration.ZERO, Duration.ZERO) shouldBe NowPlayingTimes("0:00", "")
		NowPlayingTimes.of(126.seconds, 125.seconds).remaining shouldBe "-0:00"
	}

	test("A track that is in the queue twice has two cards") {
		page { player, model ->
			val item = song("One")
			player.tracks.value = listOf(track(item), track(song("Two")), track(item))
			testScheduler.runCurrent()
			model.queue.value.shouldBeNull()

			model.setFactory(::card)
			testScheduler.runCurrent()
			val keys = model.queue.value.shouldNotBeNull().entries.map { it.model.key }
			keys.toSet().size shouldBe 3

			player.tracks.value = emptyList()
			testScheduler.runCurrent()
			model.queue.value.shouldBeNull()
		}
	}

	test("A track keeps its card when the ones before it are over, also if one of them was the same") {
		page { player, model ->
			val item = song("One")
			val tracks = listOf(track(item), track(song("Two")), track(item), track(song("Three")))
			player.tracks.value = tracks
			model.setFactory(::card)
			testScheduler.runCurrent()
			val keys = model.queue.value.shouldNotBeNull().entries.map { it.model.key }

			// Made anew from the same entries of the queue with every change
			player.tracks.value = tracks.drop(1).map { AudioQueueBaseRowItem((it as AudioQueueBaseRowItem).queueEntry) }
			testScheduler.runCurrent()
			model.queue.value.shouldNotBeNull().entries.map { it.model.key } shouldBe keys.drop(1)
		}
	}

	test("Setting a favorite reaches the menu of the track") {
		page { player, model ->
			val item = song("One")
			val playing = track(item)
			player.loader = LibraryItemLoader { id -> song("Renamed", id).copy(userData = userData(favorite = true, played = false)) }
			player.tracks.value = listOf(playing, track(song("Two")))
			model.setFactory(::card)
			testScheduler.runCurrent()

			model.onItemChanged(item.id)
			testScheduler.runCurrent()

			val row = model.queue.value.shouldNotBeNull().entries.first().row as AudioQueueBaseRowItem
			row.baseItem?.userData?.isFavorite shouldBe true
			row.baseItem?.name shouldBe "One"
			row.queueEntry shouldBe playing.queueEntry
		}
	}

	test("Without the server the queue stays as it is") {
		page { player, model ->
			val item = song("One")
			player.loader = LibraryItemLoader { throw InvalidStatusException(500) }
			player.tracks.value = listOf(track(item))
			model.setFactory(::card)
			testScheduler.runCurrent()
			val before = model.queue.value

			model.onItemChanged(item.id)
			model.onItemChanged(UUID.randomUUID())
			testScheduler.runCurrent()

			model.queue.value shouldBe before
			before shouldNotBe null
		}
	}
})
