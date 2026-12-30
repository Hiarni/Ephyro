package org.jellyfin.androidtv.ui.itemhandling

import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.CustomMessage
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.repository.CustomMessageRepository
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.data.repository.ItemMutationRepositoryImpl
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.track
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.userData
import org.jellyfin.androidtv.ui.navigation.NavigationEntry
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.Response
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.operations.ItemsApi
import org.jellyfin.sdk.api.operations.PlayStateApi
import org.jellyfin.sdk.model.api.BaseItemDtoQueryResult
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.UpdateUserItemDataDto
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

	test("the first unwatched is an episode, never the season, and starts only while the user is still on the page") {
		Dispatchers.setMain(UnconfinedTestDispatcher())
		try {
			val answer = CompletableDeferred<Response<BaseItemDtoQueryResult>>()
			val asked = slot<Collection<ItemFilter>>()
			val items = mockk<ItemsApi> {
				coEvery {
					getItems(
						parentId = any(), recursive = any(), isMissing = any(), sortBy = any(), sortOrder = any(), limit = any(),
						excludeItemTypes = any(), filters = capture(asked),
					)
				} coAnswers { answer.await() }
			}
			val api = mockk<ApiClient> { every { getOrCreateApi(ItemsApi::class, any()) } returns items }
			val pages = MutableStateFlow(listOf(NavigationEntry(1, mockk())))
			val navigation = mockk<NavigationRepository> { every { backStack } returns pages }
			val playback = mockk<PlaybackHelper>(relaxed = true)
			val owner = mockk<LifecycleOwner>()
			val activity = mockk<ComponentActivity>(relaxed = true) {
				every { lifecycle } returns LifecycleRegistry.createUnsafe(owner).apply { currentState = Lifecycle.State.RESUMED }
			}
			val series = ItemTestItems.row(ItemTestItems.folder(BaseItemKind.SERIES))
			ItemActionHandler(api, mockk(), navigation, mockk(), mockk(), playback).perform(ItemMenuAction.PlayFirstUnwatched, series, activity)
			coVerify(timeout = 5_000) {
				items.getItems(
					parentId = any(), recursive = any(), isMissing = any(), sortBy = any(), sortOrder = any(), limit = any(),
					excludeItemTypes = any(), filters = any(),
				)
			}
			asked.captured.toSet() shouldBe setOf(ItemFilter.IS_UNPLAYED, ItemFilter.IS_NOT_FOLDER)

			pages.value = listOf(NavigationEntry(2, mockk()))
			answer.complete(Response(BaseItemDtoQueryResult(listOf(ItemTestItems.item(BaseItemKind.EPISODE)), 1, 0), 200, emptyMap()))
			verify(exactly = 0) { playback.retrieveAndPlay(any(), any(), any()) }
		} finally {
			Dispatchers.resetMain()
		}
	}

	test("a watched mark makes the home screen load resume and next up anew") {
		val refresh = DataRefreshService()
		val state = mockk<PlayStateApi> { coEvery { markPlayedItem(itemId = itemId) } returns Response(userData(), 200, emptyMap()) }
		val api = mockk<ApiClient> { every { getOrCreateApi(PlayStateApi::class, any()) } returns state }
		ItemMutationRepositoryImpl(api, refresh).setPlayed(itemId, true)

		refresh.lastTvPlayback.shouldNotBeNull()
		refresh.lastMoviePlayback.shouldNotBeNull()
		refresh.lastPlayback.shouldBeNull()
	}

	test("leaving continue watching clears only the position and loads the home rows anew") {
		val refresh = DataRefreshService()
		val sent = slot<UpdateUserItemDataDto>()
		val items = mockk<ItemsApi> {
			coEvery { updateItemUserData(itemId = itemId, data = capture(sent)) } returns Response(userData(), 200, emptyMap())
		}
		val api = mockk<ApiClient> { every { getOrCreateApi(ItemsApi::class, any()) } returns items }
		ItemMutationRepositoryImpl(api, refresh).forgetPosition(itemId)

		sent.captured shouldBe UpdateUserItemDataDto(playbackPositionTicks = 0)
		refresh.lastTvPlayback.shouldNotBeNull()
		refresh.lastMoviePlayback.shouldNotBeNull()
		refresh.lastPlayback.shouldBeNull()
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
		every { mediaManager.currentAudioEntry } returns null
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
		every { mediaManager.currentAudioEntry } returns null

		val menu = handler(mockk(), mockk(), mediaManager).menu(ItemTestItems.queueRow(playing))
		menu.map { it.action } shouldBe listOf(
			ItemMenuAction.GoToNowPlaying,
			ItemMenuAction.MarkFavorite,
			ItemMenuAction.RemoveFromQueue,
			ItemMenuAction.ClearQueue,
		)
	}
})
