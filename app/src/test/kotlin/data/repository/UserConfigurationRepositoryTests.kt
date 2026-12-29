package org.jellyfin.androidtv.data.repository

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.auth.repository.UserRepositoryImpl
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.Response
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.operations.UserApi
import org.jellyfin.sdk.model.api.SubtitlePlaybackMode
import org.jellyfin.sdk.model.api.UserConfiguration
import org.jellyfin.sdk.model.api.UserDto
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class UserConfigurationRepositoryTests : FunSpec({
	fun user(excluded: UUID? = null) = UserDto(
		id = UUID.randomUUID(),
		hasPassword = true,
		hasConfiguredPassword = true,
		hasConfiguredEasyPassword = false,
		configuration = UserConfiguration(
			playDefaultAudioTrack = true,
			displayMissingEpisodes = false,
			groupedFolders = emptyList(),
			subtitleMode = SubtitlePlaybackMode.DEFAULT,
			displayCollectionsView = false,
			enableLocalPassword = false,
			orderedViews = emptyList(),
			latestItemsExcludes = listOfNotNull(excluded),
			myMediaExcludes = emptyList(),
			hidePlayedInLatest = true,
			rememberAudioSelections = true,
			rememberSubtitleSelections = true,
			enableNextEpisodeAutoPlay = true,
		),
	)

	test("only the one setting changes, based on what the server has now") {
		runTest {
			val atStart = user()
			val now = user(excluded = UUID.randomUUID()).copy(id = atStart.id)
			val sent = slot<UserConfiguration>()
			val userApi = mockk<UserApi> {
				coEvery { getCurrentUser() } returns Response(now, 200, emptyMap())
				coEvery { updateUserConfiguration(atStart.id, capture(sent)) } returns Response(Unit, 204, emptyMap())
			}
			val users = UserRepositoryImpl().apply { setCurrentUser(atStart) }
			users.currentUser.value.latestWatched shouldBe false

			val refresh = DataRefreshService()
			var outdated = false
			val follower = launch(Dispatchers.Unconfined) {
				users.currentUser.collect { if (it.latestWatched) outdated = refresh.lastLibraryChange != null }
			}
			UserConfigurationRepository(
				mockk<ApiClient> { every { getOrCreateApi(UserApi::class, any()) } returns userApi }, users, refresh,
			).setLatestWatched(true)
			follower.cancel()

			sent.captured shouldBe now.configuration?.copy(hidePlayedInLatest = false)
			users.currentUser.value.latestWatched shouldBe true
			// Who follows the user finds the rows outdated already
			outdated shouldBe true
		}
	}

	test("nothing changes here when the server does not take it") {
		runTest {
			val user = user()
			val userApi = mockk<UserApi> {
				coEvery { getCurrentUser() } returns Response(user, 200, emptyMap())
				coEvery { updateUserConfiguration(any(), any()) } throws InvalidStatusException(403)
			}
			val users = UserRepositoryImpl().apply { setCurrentUser(user) }
			val refresh = DataRefreshService()
			shouldThrow<InvalidStatusException> {
				UserConfigurationRepository(
					mockk<ApiClient> { every { getOrCreateApi(UserApi::class, any()) } returns userApi }, users, refresh,
				).setLatestWatched(true)
			}
			users.currentUser.value shouldBe user
			refresh.lastLibraryChange.shouldBeNull()
		}
	}
})
