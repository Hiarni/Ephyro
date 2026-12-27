package org.jellyfin.androidtv.ui.player.photo

import androidx.lifecycle.viewModelScope
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.tv.detailItem
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import java.util.UUID

private const val DELAY = 8_000L

@OptIn(ExperimentalCoroutinesApi::class)
class PhotoPlayerViewModelTests : FunSpec({
	val photos = listOf("1", "2", "3").map { detailItem(BaseItemKind.PHOTO, it) }
	val preferences = mockk<UserPreferences> { every { this@mockk[UserPreferences.photoPlayerPresentationDelay] } returns DELAY }

	fun server(album: List<BaseItemDto>?, photo: BaseItemDto? = photos[1]) = object : PhotoServer {
		override suspend fun photo(id: UUID) = photo ?: throw ApiClientException("photo")
		override suspend fun album(photo: BaseItemDto, sortBy: Collection<ItemSortBy>, sortOrder: SortOrder) =
			album ?: throw ApiClientException("album")
	}

	suspend fun PhotoPlayerViewModel.load() = loadItem(photos[1].id, setOf(ItemSortBy.SORT_NAME), SortOrder.ASCENDING)

	fun player(server: PhotoServer, block: suspend TestScope.(PhotoPlayerViewModel) -> Unit) = runTest {
		Dispatchers.setMain(StandardTestDispatcher(testScheduler))
		val model = PhotoPlayerViewModel(server, preferences)
		try {
			block(model)
		} finally {
			model.viewModelScope.cancel()
			Dispatchers.resetMain()
		}
	}

	fun PhotoPlayerViewModel.name() = currentItem.value?.name

	test("the slideshow waits while the page is not on the screen") {
		player(server(photos)) { model ->
			model.load()
			model.startPresentation()
			model.setShown(false)
			advanceTimeBy(5 * DELAY)
			model.name() shouldBe "2"

			model.setShown(true)
			advanceTimeBy(DELAY + 1)
			model.name() shouldBe "3"
		}
	}

	test("the album goes round in both directions") {
		player(server(photos)) { model ->
			model.load() shouldBe true
			model.showNext()
			model.showNext()
			model.name() shouldBe "1"
			model.showPrevious()
			model.name() shouldBe "3"
		}
	}

	test("a photo the album does not know comes first") {
		player(server(listOf(photos[0], photos[2]))) { model ->
			model.load() shouldBe true
			model.showPrevious()
			model.name() shouldBe "3"
			model.showNext()
			model.name() shouldBe "2"
		}
	}

	test("without an answer there is no photo, without its album only this one") {
		player(server(photos, photo = null)) { model ->
			model.load() shouldBe false
			model.currentItem.value.shouldBeNull()
			model.showNext()
		}
		player(server(null)) { model ->
			model.load() shouldBe true
			model.showNext()
			model.name() shouldBe "2"
		}
	}

	test("built anew it stays on the photo it was on") {
		player(server(photos)) { model ->
			model.load()
			model.showNext()
			model.load() shouldBe true
			model.name() shouldBe "3"
		}
	}

	test("the slideshow changes the photo after its time, counted anew after a key") {
		player(server(photos)) { model ->
			model.load()
			model.startPresentation()
			advanceTimeBy(DELAY + 1)
			model.name() shouldBe "3"
			advanceTimeBy(DELAY / 2)
			model.showNext()
			advanceTimeBy(DELAY / 2 + 1)
			model.name() shouldBe "1"
			advanceTimeBy(DELAY / 2)
			model.name() shouldBe "2"
			model.stopPresentation()
			advanceTimeBy(DELAY * 2)
			model.name() shouldBe "2"
		}
	}
})
