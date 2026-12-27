package org.jellyfin.androidtv.preference

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.ui.settings.screen.library.applyToAllLibraries
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import java.util.UUID

class ApplyToAllLibrariesTests : FunSpec({
	test("every library and both music lists get the value, also when the page closes meanwhile") {
		runTest {
			val remote = FakeDisplayPreferencesRemote().apply { onUpdate = { delay(1_000) } }
			val repository = PreferencesRepository(mockk(relaxed = true), mockk(relaxed = true), StandardTestDispatcher(testScheduler)) { libraryPreferences(remote, it) }
			fun library(type: CollectionType) = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.COLLECTION_FOLDER, collectionType = type, displayPreferencesId = "$type")
			val music = library(CollectionType.MUSIC)
			val views = mockk<UserViewsRepository> {
				every { views } returns flowOf(listOf(library(CollectionType.MOVIES), music, library(CollectionType.LIVETV), library(CollectionType.TVSHOWS)))
				every { allowGridView(any()) } answers { firstArg<CollectionType?>() !in setOf(CollectionType.MUSIC, CollectionType.LIVETV) }
			}
			val page = launch { applyToAllLibraries(views, repository) { it[LibraryPreferences.posterScale] = 150 } }
			advanceTimeBy(500)
			page.cancel()
			advanceUntilIdle()
			remote.updates.map { it.first } shouldBe listOf("${CollectionType.MOVIES}", "${music.id}AL", "${music.id}AR", "${CollectionType.TVSHOWS}")
			remote.updates.last().second.customPrefs["PosterScale"] shouldBe "150"
		}
	}
})
