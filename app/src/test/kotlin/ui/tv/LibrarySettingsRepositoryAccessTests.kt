package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.constant.GridDirection
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.constant.PosterSize
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.preference.FakeDisplayPreferencesRemote
import org.jellyfin.androidtv.preference.LibraryPreferences
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.androidtv.preference.displayPreferencesDto
import org.jellyfin.androidtv.preference.libraryPreferences
import org.jellyfin.androidtv.ui.tv.library.DataRefreshLibrarySignals
import org.jellyfin.androidtv.ui.tv.library.LibrarySettings
import org.jellyfin.androidtv.ui.tv.library.LibrarySettingsRepositoryAccess
import org.jellyfin.androidtv.ui.tv.rows.DataRefreshRowSignals
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import java.time.Instant
import java.util.UUID

private fun TestScope.repository(remote: FakeDisplayPreferencesRemote) = PreferencesRepository(
	liveTvPreferences = mockk(relaxed = true),
	userSettingPreferences = mockk(relaxed = true),
	ioDispatcher = StandardTestDispatcher(testScheduler),
	createLibraryPreferences = { id -> libraryPreferences(remote, id) },
)

class LibrarySettingsRepositoryAccessTests : FunSpec({
	test("a failed load gives null and a later save writes nothing to the server") {
		runTest {
			val remote = FakeDisplayPreferencesRemote(failing = true)
			val access = LibrarySettingsRepositoryAccess(repository(remote))

			access.load("movies").shouldBeNull()

			remote.failing = false
			access.saveFilters("movies", favorites = true, unwatched = true, ItemSortBy.DATE_CREATED, SortOrder.DESCENDING)
			advanceUntilIdle()
			remote.updates.shouldBeEmpty()
		}
	}

	test("load reads the grid's part of the stored preferences") {
		runTest {
			val remote = FakeDisplayPreferencesRemote(
				document = displayPreferencesDto(
					mapOf(
						"PosterScale" to "150",
						"FilterFavoritesOnly" to "true",
					)
				)
			)
			val access = LibrarySettingsRepositoryAccess(repository(remote))

			val settings = access.load("movies").shouldNotBeNull()
			settings.posterScale shouldBe 150
			settings.favorites shouldBe true
			settings.unwatched shouldBe false
			settings.imageType shouldBe ImageType.POSTER
			settings.posterSize shouldBe PosterSize.MED
			settings.gridDirection shouldBe GridDirection.HORIZONTAL
		}
	}

	test("saving sets sorting and filters in the loaded store and commits it through the repository") {
		runTest {
			val remote = FakeDisplayPreferencesRemote(document = displayPreferencesDto(mapOf("PosterScale" to "120")))
			val repository = repository(remote)
			val access = LibrarySettingsRepositoryAccess(repository)
			access.load("movies").shouldNotBeNull()
			val revision = repository.libraryPreferencesRevision.value

			access.saveFilters("movies", favorites = true, unwatched = true, ItemSortBy.DATE_CREATED, SortOrder.DESCENDING)
			advanceUntilIdle()

			repository.libraryPreferencesRevision.value shouldBe revision + 1
			remote.updates shouldHaveSize 1
			remote.updates.single().first shouldBe "movies"

			// What was written reads back as the same values, with the other keys kept
			val stored = remote.updates.single().second
			val reread = LibrarySettingsRepositoryAccess(repository(FakeDisplayPreferencesRemote(document = stored)))
				.load("movies")
				.shouldNotBeNull()
			reread.favorites shouldBe true
			reread.unwatched shouldBe true
			reread.sortBy shouldBe ItemSortBy.DATE_CREATED
			reread.sortOrder shouldBe SortOrder.DESCENDING
			reread.posterScale shouldBe 120
		}
	}

	test("saving writes into the store the settings dialog shares") {
		runTest {
			val remote = FakeDisplayPreferencesRemote()
			val repository = repository(remote)
			val access = LibrarySettingsRepositoryAccess(repository)
			access.load("movies").shouldNotBeNull()

			access.saveFilters("movies", favorites = false, unwatched = true, ItemSortBy.SORT_NAME, SortOrder.ASCENDING)
			advanceUntilIdle()

			repository.loadLibraryPreferences("movies")[LibraryPreferences.filterUnwatchedOnly] shouldBe true
		}
	}

	test("a library that was never loaded is not saved") {
		runTest {
			val remote = FakeDisplayPreferencesRemote()
			val access = LibrarySettingsRepositoryAccess(repository(remote))

			access.saveFilters("shows", favorites = true, unwatched = false, ItemSortBy.SORT_NAME, SortOrder.ASCENDING)
			advanceUntilIdle()

			remote.updates.shouldBeEmpty()
		}
	}

	test("the current values show a change of the settings dialog, also while the preferences can't be loaded") {
		runTest {
			val remote = FakeDisplayPreferencesRemote(failing = true)
			val repository = repository(remote)
			val access = LibrarySettingsRepositoryAccess(repository)
			access.load("movies").shouldBeNull()

			// The dialog works on the shared store with defaults
			val dialogStore = repository.loadLibraryPreferences("movies")
			dialogStore[LibraryPreferences.gridDirection] = GridDirection.VERTICAL
			dialogStore[LibraryPreferences.imageType] = ImageType.THUMB

			val layout = access.current("movies").shouldNotBeNull()
			layout.gridDirection shouldBe GridDirection.VERTICAL
			layout.imageType shouldBe ImageType.THUMB
			layout.sortBy shouldBe LibrarySettings().sortBy
		}
	}

	test("opened again while the preferences still can't be loaded, grid and dialog show the same values") {
		runTest {
			val remote = FakeDisplayPreferencesRemote(failing = true)
			val repository = repository(remote)
			val access = LibrarySettingsRepositoryAccess(repository)
			access.load("movies").shouldBeNull()
			repository.loadLibraryPreferences("movies")[LibraryPreferences.gridDirection] = GridDirection.VERTICAL

			// Opened again: the load fails once more, the first layout comes from the store the dialog will show
			access.load("movies").shouldBeNull()
			val dialogStore = repository.loadLibraryPreferences("movies")
			access.current("movies").shouldNotBeNull().gridDirection shouldBe dialogStore[LibraryPreferences.gridDirection]
			remote.updates.shouldBeEmpty()
		}
	}

	test("the current values are there at once while a save of the dialog still waits for the server") {
		runTest {
			val remote = FakeDisplayPreferencesRemote()
			val repository = repository(remote)
			val access = LibrarySettingsRepositoryAccess(repository)
			access.load("movies").shouldNotBeNull()

			val answer = CompletableDeferred<Unit>()
			remote.onUpdate = { answer.await() }
			val dialogStore = repository.loadLibraryPreferences("movies")
			dialogStore[LibraryPreferences.gridDirection] = GridDirection.VERTICAL
			repository.commitLibraryPreferences(dialogStore)
			runCurrent()

			// The save holds the repository's lock, reading the current values does not wait for it
			access.current("movies").shouldNotBeNull().gridDirection shouldBe GridDirection.VERTICAL
			remote.updates.shouldBeEmpty()

			answer.complete(Unit)
			advanceUntilIdle()
			remote.updates shouldHaveSize 1
		}
	}

	test("a library that was never loaded has no current values") {
		val access = LibrarySettingsRepositoryAccess(mockk(relaxed = true))
		access.current("shows").shouldBeNull()
	}

	test("refresh signals read the deleted item without and with taking it") {
		val service = DataRefreshService()
		val signals = DataRefreshLibrarySignals(service)
		val id = UUID.randomUUID()

		signals.deletedItemId().shouldBeNull()
		service.lastDeletedItemId = id
		signals.deletedItemId() shouldBe id
		service.lastDeletedItemId shouldBe id

		// The page below shows it too
		val below = DataRefreshRowSignals(service)
		service.lastDeletedItemId = id
		signals.takeDeletedItemId() shouldBe id
		signals.takeDeletedItemId().shouldBeNull()
		below.deletedItemId() shouldBe id
		below.deletionHandled()
		below.deletedItemId().shouldBeNull()

		// A page opened later never had it, and the same item can go again
		DataRefreshRowSignals(service).deletedItemId().shouldBeNull()
		service.lastDeletedItemId = id
		signals.deletedItemId() shouldBe id
	}

	test("the last change is the newest of playback, favorite and library change") {
		val service = DataRefreshService()
		val signals = DataRefreshLibrarySignals(service)
		signals.lastChange().shouldBeNull()

		val older = Instant.parse("2026-12-01T10:00:00Z")
		val newer = Instant.parse("2026-12-02T10:00:00Z")
		service.lastPlayback = older
		signals.lastChange() shouldBe older

		service.lastFavoriteUpdate = newer
		service.lastLibraryChange = older
		signals.lastChange() shouldBe newer

		// Movie and series playback alone are not a change of the grid
		service.lastMoviePlayback = Instant.parse("2026-12-03T10:00:00Z")
		signals.lastChange() shouldBe newer
	}
})
