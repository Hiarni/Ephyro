package org.jellyfin.androidtv.ui.itemhandling

import android.view.KeyEvent
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import org.jellyfin.androidtv.data.model.ChapterItemInfo
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.folder
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.item
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.queueRow
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.row
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.track
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.BaseItemPerson
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import java.util.UUID

class ItemKeyRulesTests : FunSpec({
	val idle = AudioState()
	val playing = AudioState(isPlaying = true, hasQueueItems = true, queueSize = 3, currentItem = track())
	val play = KeyEvent.KEYCODE_MEDIA_PLAY

	fun person() = BaseItemPersonBaseRowItem(BaseItemPerson(name = "Anna", id = UUID.randomUUID(), type = PersonKind.ACTOR))
	fun chapter() = ChapterItemInfoBaseRowItem(ChapterItemInfo(UUID.randomUUID(), "Intro", 0, null))
	fun gridButton() = GridButtonBaseRowItem(GridButton(1000, "Guide"))
	fun seriesTimer() = SeriesTimerInfoDtoBaseRowItem(SeriesTimerInfoDto(id = UUID.randomUUID().toString()))

	fun playMenu(result: ItemKeyResult) = (result as ItemKeyResult.Menu).entries.map { it.action }

	test("PLAY and PLAY_PAUSE start films, episodes, videos, trailers and tracks right away") {
		for (type in listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE, BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO, BaseItemKind.AUDIO_BOOK, BaseItemKind.TRAILER)) {
			val movie = item(type)
			ItemKeyRules.decide(play, row(movie), idle) shouldBe ItemKeyResult.Play(movie.id)
			ItemKeyRules.decide(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, row(movie), idle) shouldBe ItemKeyResult.Play(movie.id)
		}
		val song = track()
		ItemKeyRules.decide(play, row(song), idle) shouldBe ItemKeyResult.Play(song.id)
	}

	test("PLAY on a container opens the play menu, for music the music play menu") {
		for (type in listOf(BaseItemKind.SERIES, BaseItemKind.SEASON, BaseItemKind.BOX_SET)) {
			playMenu(ItemKeyRules.decide(play, row(folder(type)), idle)) shouldBe
				listOf(ItemMenuAction.PlayFirstUnwatched, ItemMenuAction.Play, ItemMenuAction.PlayShuffle)
		}
		for (type in listOf(BaseItemKind.MUSIC_ALBUM, BaseItemKind.MUSIC_ARTIST)) {
			playMenu(ItemKeyRules.decide(play, row(folder(type)), idle)) shouldBe
				listOf(ItemMenuAction.Play, ItemMenuAction.PlayShuffle, ItemMenuAction.AddToQueue)
		}
		playMenu(ItemKeyRules.decide(play, row(folder(BaseItemKind.PLAYLIST, MediaType.AUDIO)), idle)) shouldBe
			listOf(ItemMenuAction.Play, ItemMenuAction.PlayShuffle, ItemMenuAction.AddToQueue)
		playMenu(ItemKeyRules.decide(play, row(folder(BaseItemKind.PLAYLIST, MediaType.VIDEO)), idle)) shouldBe
			listOf(ItemMenuAction.Play, ItemMenuAction.PlayShuffle)
	}

	test("PLAY on a photo starts the slideshow, even while music plays") {
		val photo = item(BaseItemKind.PHOTO)
		ItemKeyRules.decide(play, row(photo), idle) shouldBe ItemKeyResult.Slideshow(photo.id)
		ItemKeyRules.decide(play, row(photo), playing) shouldBe ItemKeyResult.Slideshow(photo.id)
	}

	test("while music plays PLAY goes to the media session on every other card") {
		ItemKeyRules.decide(play, row(item(BaseItemKind.MOVIE)), playing) shouldBe ItemKeyResult.Pass
		ItemKeyRules.decide(play, row(folder(BaseItemKind.SERIES)), playing) shouldBe ItemKeyResult.Pass
		ItemKeyRules.decide(play, row(item(BaseItemKind.TV_CHANNEL)), playing) shouldBe ItemKeyResult.Pass
		ItemKeyRules.decide(play, queueRow(), playing) shouldBe ItemKeyResult.Pass
	}

	test("an item that cannot be played does not consume PLAY") {
		ItemKeyRules.decide(play, row(item(BaseItemKind.MOVIE, isPlaceHolder = true)), idle) shouldBe ItemKeyResult.Pass
		ItemKeyRules.decide(play, row(item(BaseItemKind.SERIES, folder = true, children = 0)), idle) shouldBe ItemKeyResult.Pass
	}

	test("PLAY on a track in the queue opens the queue menu") {
		val entry = queueRow()
		val result = ItemKeyRules.decide(play, entry, idle)
		result.shouldBeInstanceOf<ItemKeyResult.Menu>()
		result.entries.first().action shouldBe ItemMenuAction.PlayFromHere
	}

	test("PLAY tunes channels, plays recordings and tunes the channel of a program") {
		val channel = item(BaseItemKind.TV_CHANNEL)
		ItemKeyRules.decide(play, row(channel), idle) shouldBe ItemKeyResult.Play(channel.id)
		val recording = item(BaseItemKind.RECORDING)
		ItemKeyRules.decide(play, row(recording), idle) shouldBe ItemKeyResult.Play(recording.id)
		val channelId = UUID.randomUUID()
		ItemKeyRules.decide(play, row(item(BaseItemKind.PROGRAM, channelId = channelId)), idle) shouldBe ItemKeyResult.Play(channelId)
		ItemKeyRules.decide(play, row(item(BaseItemKind.PROGRAM)), idle) shouldBe ItemKeyResult.Pass
	}

	test("PLAY passes on people, chapters, buttons, timers and other kinds") {
		for (card in listOf(person(), chapter(), gridButton(), seriesTimer())) {
			ItemKeyRules.decide(play, card, idle) shouldBe ItemKeyResult.Pass
		}
		ItemKeyRules.decide(play, row(folder(BaseItemKind.FOLDER)), idle) shouldBe ItemKeyResult.Pass
	}

	test("MENU and Y open the item menu on the listed kinds") {
		val kinds = listOf(
			BaseItemKind.MOVIE, BaseItemKind.EPISODE, BaseItemKind.VIDEO, BaseItemKind.SERIES, BaseItemKind.SEASON,
			BaseItemKind.BOX_SET, BaseItemKind.MUSIC_ALBUM, BaseItemKind.MUSIC_ARTIST, BaseItemKind.PLAYLIST,
			BaseItemKind.AUDIO, BaseItemKind.TRAILER,
		)
		for (kind in kinds) {
			val card = row(folder(kind))
			val menu = ItemMenuModel.menu(card, card.baseItem?.userData, idle)
			ItemKeyRules.decide(KeyEvent.KEYCODE_MENU, card, idle) shouldBe ItemKeyResult.Menu(menu)
			ItemKeyRules.decide(KeyEvent.KEYCODE_BUTTON_Y, card, idle).shouldBeInstanceOf<ItemKeyResult.Menu>()
		}
		// Also while music plays
		ItemKeyRules.decide(KeyEvent.KEYCODE_MENU, row(item(BaseItemKind.MOVIE)), playing).shouldBeInstanceOf<ItemKeyResult.Menu>()
	}

	test("MENU on a queue entry opens the queue menu") {
		val result = ItemKeyRules.decide(KeyEvent.KEYCODE_MENU, queueRow(), playing)
		result.shouldBeInstanceOf<ItemKeyResult.Menu>()
		result.entries.map { it.action } shouldBe listOf(
			ItemMenuAction.PlayFromHere,
			ItemMenuAction.GoToNowPlaying,
			ItemMenuAction.ShuffleQueue,
			ItemMenuAction.MarkFavorite,
			ItemMenuAction.RemoveFromQueue,
			ItemMenuAction.ClearQueue,
		)
	}

	test("MENU is consumed on every other card without a menu") {
		val cards = listOf(
			row(item(BaseItemKind.PHOTO)),
			row(folder(BaseItemKind.FOLDER)),
			row(item(BaseItemKind.TV_CHANNEL)),
			row(item(BaseItemKind.PROGRAM)),
			row(item(BaseItemKind.RECORDING)),
			person(),
			chapter(),
			gridButton(),
			seriesTimer(),
		)
		for (card in cards) {
			ItemKeyRules.decide(KeyEvent.KEYCODE_MENU, card, idle) shouldBe ItemKeyResult.Consumed
			ItemKeyRules.decide(KeyEvent.KEYCODE_BUTTON_Y, card, idle) shouldBe ItemKeyResult.Consumed
		}
	}

	test("other keys pass") {
		ItemKeyRules.decide(KeyEvent.KEYCODE_DPAD_CENTER, row(item(BaseItemKind.MOVIE)), idle) shouldBe ItemKeyResult.Pass
		ItemKeyRules.decide(KeyEvent.KEYCODE_MEDIA_PAUSE, row(item(BaseItemKind.MOVIE)), idle) shouldBe ItemKeyResult.Pass
	}
})
