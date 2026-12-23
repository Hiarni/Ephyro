package org.jellyfin.androidtv.ui.itemhandling

import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.CustomMessage
import org.jellyfin.androidtv.data.repository.CustomMessageRepository
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.track
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.userData
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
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

	test("a favorite or watched mark picked in the card menu says so when the server does not take it") {
		Dispatchers.setMain(UnconfinedTestDispatcher())
		mockkStatic(Toast::class)
		try {
			every { Toast.makeText(any(), any<Int>(), any()) } returns mockk(relaxed = true)
			val mutations = mockk<ItemMutationRepository>()
			coEvery { mutations.setFavorite(any(), any()) } throws ApiClientException("offline")
			coEvery { mutations.setPlayed(any(), any()) } throws ApiClientException("offline")
			val owner = mockk<LifecycleOwner>()
			val activity = mockk<ComponentActivity>(relaxed = true) {
				every { lifecycle } returns LifecycleRegistry.createUnsafe(owner).apply { currentState = Lifecycle.State.RESUMED }
			}
			val film = ItemTestItems.row(ItemTestItems.item(BaseItemKind.MOVIE))

			val handler = handler(mutations, mockk())
			handler.perform(ItemMenuAction.MarkFavorite, film, activity)
			verify(exactly = 1) { Toast.makeText(any(), R.string.favorite_change_failed, any()) }
			handler.perform(ItemMenuAction.MarkPlayed, film, activity)
			verify(exactly = 1) { Toast.makeText(any(), R.string.played_change_failed, any()) }
		} finally {
			unmockkStatic(Toast::class)
			Dispatchers.resetMain()
		}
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
