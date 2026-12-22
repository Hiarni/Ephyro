package org.jellyfin.androidtv.ui.itemhandling

import android.view.KeyEvent
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.jellyfin.androidtv.constant.CustomMessage
import org.jellyfin.androidtv.data.repository.CustomMessageRepository
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.track
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.userData
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

class ItemActionHandlerTests : FunSpec({
	val itemId = UUID.randomUUID()

	fun handler(mutations: ItemMutationRepository, messages: CustomMessageRepository, mediaManager: MediaManager = mockk()) =
		ItemActionHandler(
			api = mockk(),
			mediaManager = mediaManager,
			navigationRepository = mockk(),
			itemMutationRepository = mutations,
			customMessageRepository = messages,
			playbackHelper = mockk(),
		)

	test("favorite and played send the item changed event with the id after the server call") {
		val mutations = mockk<ItemMutationRepository>()
		val messages = mockk<CustomMessageRepository>(relaxed = true)
		coEvery { mutations.setFavorite(itemId, true) } returns userData(favorite = true)
		coEvery { mutations.setPlayed(itemId, false) } returns userData()

		handler(mutations, messages).markFavorite(itemId, true)
		handler(mutations, messages).markPlayed(itemId, false)

		coVerifyOrder {
			mutations.setFavorite(itemId, true)
			messages.pushMessage(CustomMessage.RefreshCurrentItem(itemId))
			mutations.setPlayed(itemId, false)
			messages.pushMessage(CustomMessage.RefreshCurrentItem(itemId))
		}
	}

	test("a failed call sends no event and leaves the server error to the caller's guard") {
		val mutations = mockk<ItemMutationRepository>()
		val messages = mockk<CustomMessageRepository>(relaxed = true)
		coEvery { mutations.setPlayed(itemId, true) } throws ApiClientException("offline")

		shouldThrow<ApiClientException> { handler(mutations, messages).markPlayed(itemId, true) }
		verify(exactly = 0) { messages.pushMessage(any()) }
	}

	test("the key decision on key down starts nothing and lets PLAY through while music plays") {
		val mediaManager = mockk<MediaManager>()
		val film = ItemTestItems.row(ItemTestItems.item(BaseItemKind.MOVIE))
		every { mediaManager.hasAudioQueueItems() } returns true
		every { mediaManager.currentAudioQueueSize } returns 1
		every { mediaManager.currentAudioItem } returns null
		every { mediaManager.isPlayingAudio } returnsMany listOf(false, true)

		// The strict mocks of the player and the navigation would fail on any playback
		val handler = handler(mockk(), mockk(), mediaManager)
		handler.decide(KeyEvent.KEYCODE_MEDIA_PLAY, film) shouldBe ItemKeyResult.Play(film.baseItem!!.id)
		handler.decide(KeyEvent.KEYCODE_MEDIA_PLAY, film) shouldBe ItemKeyResult.Pass
	}

	test("the menu follows the state of the music player") {
		val mediaManager = mockk<MediaManager>()
		val playing = track()
		every { mediaManager.isPlayingAudio } returns true
		every { mediaManager.hasAudioQueueItems() } returns true
		every { mediaManager.currentAudioQueueSize } returns 1
		every { mediaManager.currentAudioItem } returns playing

		val menu = handler(mockk(), mockk(), mediaManager).menu(ItemTestItems.queueRow(playing))
		menu.map { it.action } shouldBe listOf(
			ItemMenuAction.GoToNowPlaying,
			ItemMenuAction.MarkFavorite,
			ItemMenuAction.RemoveFromQueue,
			ItemMenuAction.ClearQueue,
		)
	}
})
