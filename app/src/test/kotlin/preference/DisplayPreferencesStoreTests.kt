package org.jellyfin.androidtv.preference

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.constant.PosterSize
import org.jellyfin.androidtv.preference.store.DisplayPreferencesRemote
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.model.api.DisplayPreferencesDto
import org.jellyfin.sdk.model.api.ScrollDirection
import org.jellyfin.sdk.model.api.SortOrder

/**
 * Server side for tests: answers with [document] or fails while [failing] is set, and records every save. [session]
 * stands for the signed in user.
 */
internal class FakeDisplayPreferencesRemote(
	var document: DisplayPreferencesDto = displayPreferencesDto(),
	var failing: Boolean = false,
	override var session: Any? = "user-a",
) : DisplayPreferencesRemote {
	val gets = mutableListOf<String>()
	val updates = mutableListOf<Pair<String, DisplayPreferencesDto>>()

	// Called inside a save, e.g. to hold it until a test lets it go
	var onUpdate: suspend () -> Unit = {}

	override suspend fun get(displayPreferencesId: String, client: String): DisplayPreferencesDto {
		gets += displayPreferencesId
		if (failing) throw ApiClientException("offline")
		return document
	}

	override suspend fun update(displayPreferencesId: String, client: String, data: DisplayPreferencesDto) {
		onUpdate()
		if (failing) throw ApiClientException("offline")
		updates += displayPreferencesId to data
		document = data
	}
}

internal fun displayPreferencesDto(customPrefs: Map<String, String?> = emptyMap()) = DisplayPreferencesDto(
	id = "server-id",
	sortBy = "SortName",
	primaryImageHeight = 300,
	primaryImageWidth = 200,
	customPrefs = customPrefs,
	rememberIndexing = true,
	scrollDirection = ScrollDirection.VERTICAL,
	rememberSorting = true,
	showBackdrop = true,
	showSidebar = false,
	sortOrder = SortOrder.DESCENDING,
	client = "jellyfin-androidtv",
)

internal fun libraryPreferences(remote: DisplayPreferencesRemote, id: String = "library") =
	LibraryPreferences(id, mockk(relaxed = true)).also { it.remote = remote }

class DisplayPreferencesStoreTests : FunSpec({
	test("a failed load leaves the store unloaded with defaults, and it never saves") {
		val remote = FakeDisplayPreferencesRemote(failing = true)
		val store = libraryPreferences(remote)

		store.update() shouldBe false
		store.isLoaded shouldBe false
		store.shouldUpdate shouldBe true
		store[LibraryPreferences.posterScale] shouldBe 100

		store[LibraryPreferences.posterScale] = 150
		remote.failing = false
		store.commit() shouldBe false
		remote.updates.shouldBeEmpty()
	}

	test("a store that was never loaded doesn't save") {
		val remote = FakeDisplayPreferencesRemote()
		val store = libraryPreferences(remote)

		store[LibraryPreferences.posterSize] = PosterSize.LARGE
		store.commit() shouldBe false
		remote.updates.shouldBeEmpty()
	}

	test("a save writes all custom preferences, keys of other clients unchanged, and keeps the rest of the document") {
		val remote = FakeDisplayPreferencesRemote(
			document = displayPreferencesDto(
				mapOf("PosterSize" to "LARGE", "PosterScale" to "100", "SomeOtherKey" to "kept", "EmptyKey" to null),
			),
		)
		val store = libraryPreferences(remote)

		store.update() shouldBe true
		store.isLoaded shouldBe true
		store[LibraryPreferences.posterSize] shouldBe PosterSize.LARGE

		store[LibraryPreferences.posterScale] = 120
		store.commit() shouldBe true

		remote.updates shouldHaveSize 1
		val (id, saved) = remote.updates.single()
		id shouldBe "library"
		saved.customPrefs shouldBe mapOf("PosterSize" to "LARGE", "PosterScale" to "120", "SomeOtherKey" to "kept", "EmptyKey" to null)
		saved.copy(customPrefs = emptyMap()) shouldBe remote.document.copy(customPrefs = emptyMap())
	}

	test("a failed reload drops the loaded values instead of saving them later") {
		val remote = FakeDisplayPreferencesRemote(document = displayPreferencesDto(mapOf("PosterScale" to "150")))
		val store = libraryPreferences(remote)
		store.update() shouldBe true

		remote.failing = true
		store.update() shouldBe false
		store.isLoaded shouldBe false
		store[LibraryPreferences.posterScale] shouldBe 100

		remote.failing = false
		store.commit() shouldBe false
		remote.updates.shouldBeEmpty()
	}

	test("a save keeps what another device changed meanwhile") {
		val remote = FakeDisplayPreferencesRemote(displayPreferencesDto(mapOf("theirs" to "old", "gone" to "x")))
		val store = libraryPreferences(remote)
		store.update()
		remote.document = displayPreferencesDto(mapOf("theirs" to "new", "added" to "y"))

		store[LibraryPreferences.posterScale] = 120
		store.commit() shouldBe true

		remote.document.customPrefs shouldBe mapOf("theirs" to "new", "added" to "y", "PosterScale" to "120")
	}

	test("a change that could not be saved goes out with the next save") {
		val remote = FakeDisplayPreferencesRemote()
		val store = libraryPreferences(remote)
		store.update()
		store[LibraryPreferences.posterScale] = 120
		remote.failing = true
		store.commit() shouldBe false
		remote.failing = false
		store[LibraryPreferences.posterSize] = PosterSize.LARGE
		store.commit() shouldBe true

		remote.document.customPrefs shouldBe mapOf("PosterScale" to "120", "PosterSize" to "LARGE")
	}

	test("a failed save reports false and the store stays loaded") {
		val remote = FakeDisplayPreferencesRemote()
		val store = libraryPreferences(remote)
		store.update() shouldBe true

		store[LibraryPreferences.posterScale] = 120
		remote.failing = true
		store.commit() shouldBe false
		store.isLoaded shouldBe true
	}

	test("after a user switch the values of the previous user are never saved, until the store is loaded again") {
		val remote = FakeDisplayPreferencesRemote(document = displayPreferencesDto(mapOf("PosterScale" to "150")))
		val store = libraryPreferences(remote)
		store.update() shouldBe true

		remote.session = "user-b"
		store[LibraryPreferences.posterScale] = 80
		store.commit() shouldBe false
		remote.updates.shouldBeEmpty()

		store.update() shouldBe true
		store[LibraryPreferences.posterScale] = 90
		store.commit() shouldBe true
		remote.updates.single().second.customPrefs shouldBe mapOf("PosterScale" to "90")
	}

	test("values that arrive after the user switched during the load count as the previous user's") {
		val remote = FakeDisplayPreferencesRemote()
		val store = libraryPreferences(remote)
		val loading = object : DisplayPreferencesRemote by remote {
			override suspend fun get(displayPreferencesId: String, client: String): DisplayPreferencesDto {
				val result = remote.get(displayPreferencesId, client)
				remote.session = "user-b"
				return result
			}
		}
		store.remote = loading

		store.update() shouldBe true
		store.commit() shouldBe false
		remote.updates.shouldBeEmpty()
	}

	test("direct saves of the same store run one after another, the newest values arrive last") {
		runTest {
			val remote = FakeDisplayPreferencesRemote()
			val store = libraryPreferences(remote)
			store.update() shouldBe true

			var running = 0
			var maxRunning = 0
			val gate = CompletableDeferred<Unit>()
			remote.onUpdate = {
				running++
				maxRunning = maxOf(maxRunning, running)
				gate.await()
				running--
			}

			store[LibraryPreferences.posterScale] = 110
			launch { store.commit() }
			runCurrent()
			store[LibraryPreferences.posterScale] = 120
			launch { store.commit() }
			runCurrent()
			running shouldBe 1

			gate.complete(Unit)
			testScheduler.advanceUntilIdle()
			maxRunning shouldBe 1
			remote.updates.map { it.second.customPrefs["PosterScale"] } shouldBe listOf("110", "120")
		}
	}
})
