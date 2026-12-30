package org.jellyfin.androidtv.data.repository

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.ui.tv.detailItem
import org.jellyfin.androidtv.ui.tv.tracks.ApiTrackListServer
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.Response
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.operations.ItemsApi
import org.jellyfin.sdk.api.operations.PlaylistsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemDtoQueryResult
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.PlaylistUserPermissions
import java.util.UUID

private fun answer(items: List<BaseItemDto>) = Response(BaseItemDtoQueryResult(items, items.size, 0), 200, emptyMap())

class PlaylistRepositoryTests : FunSpec({
	val user = UUID(0, 1)
	val lists = listOf("Eigene", "Fremde", "Kaputte").map { detailItem(BaseItemKind.PLAYLIST, it) }
	val (own, foreign, broken) = lists.map { it.id }

	val playlists = mockk<PlaylistsApi> {
		coEvery { getPlaylistUser(own, user) } returns Response(PlaylistUserPermissions(user, true), 200, emptyMap())
		coEvery { getPlaylistUser(foreign, user) } throws InvalidStatusException(404)
		coEvery { getPlaylistUser(broken, user) } throws InvalidStatusException(500)
	}
	val api = mockk<ApiClient> {
		every { getOrCreateApi(PlaylistsApi::class, any()) } returns playlists
		every { getOrCreateApi(ItemsApi::class, any()) } returns mockk(relaxed = true) {
			coEvery {
				getItems(
					includeItemTypes = setOf(BaseItemKind.PLAYLIST),
					recursive = true,
					sortBy = setOf(ItemSortBy.SORT_NAME),
					fields = setOf(ItemFields.CHILD_COUNT),
					enableTotalRecordCount = false,
				)
			} returns answer(lists)
		}
	}
	val users = mockk<UserRepository> { every { currentUser } returns MutableStateFlow(mockk { every { id } returns user }) }
	val repository = ApiPlaylistRepository(api, users, DataRefreshService())

	test("a server error is not an answer about the rights") {
		repository.canEdit(own) shouldBe true
		repository.canEdit(foreign) shouldBe false
		shouldThrow<InvalidStatusException> { repository.canEdit(broken) }
	}

	test("a broken playlist does not keep the user from the others") {
		repository.editable().map { it.name } shouldContainExactly listOf("Eigene")
	}

	test("a long playlist is asked for page by page") {
		val titles = List(700) { detailItem(BaseItemKind.AUDIO, "$it") }
		coEvery {
			playlists.getPlaylistItems(own, any(), any(), any(), any(), any(), any(), any(), any())
		} answers { answer(titles.drop(thirdArg<Int>()).take(arg(3))) }
		ApiTrackListServer(api, mockk()).tracks(lists[0]) shouldContainExactly titles
	}
})
