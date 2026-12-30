package org.jellyfin.androidtv.preference

import androidx.compose.runtime.mutableStateOf
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.constant.PosterSize
import org.jellyfin.androidtv.ui.settings.compat.StoredState
import kotlin.time.Duration.Companion.seconds

class PreferencesRepositoryTests : FunSpec({
	fun TestScope.repository(
		remote: FakeDisplayPreferencesRemote,
		created: MutableList<String> = mutableListOf(),
		liveTvPreferences: LiveTvPreferences = mockk(relaxed = true),
		userSettingPreferences: UserSettingPreferences = mockk(relaxed = true),
	) =
		PreferencesRepository(
			liveTvPreferences = liveTvPreferences,
			userSettingPreferences = userSettingPreferences,
			ioDispatcher = StandardTestDispatcher(testScheduler),
			createLibraryPreferences = { id ->
				created += id
				libraryPreferences(remote, id)
			},
		)

	// Counts saves running at the same time; each save waits until the test opens the gate
	class SaveGate(remote: FakeDisplayPreferencesRemote) {
		var running = 0
		var maxRunning = 0
		var gate = CompletableDeferred<Unit>()

		init {
			remote.onUpdate = {
				running++
				maxRunning = maxOf(maxRunning, running)
				gate.await()
				running--
			}
		}

		fun open() {
			gate.complete(Unit)
		}
	}

	test("a failed load gives null, isn't kept, and the next call asks the server again") {
		runTest {
			val remote = FakeDisplayPreferencesRemote(failing = true)
			val created = mutableListOf<String>()
			val repository = repository(remote, created)

			repository.loadLibraryPreferencesOrNull("movies").shouldBeNull()

			remote.failing = false
			val loaded = repository.loadLibraryPreferencesOrNull("movies").shouldNotBeNull()
			loaded.isLoaded shouldBe true
			remote.gets shouldBe listOf("movies", "movies")
			created shouldBe listOf("movies", "movies")

			repository.loadLibraryPreferencesOrNull("movies") shouldBeSameInstanceAs loaded
			remote.gets shouldBe listOf("movies", "movies")
		}
	}

	test("loadLibraryPreferences after a failed load returns a store with defaults that never saves") {
		runTest {
			val remote = FakeDisplayPreferencesRemote(failing = true)
			val repository = repository(remote)

			val preferences = repository.loadLibraryPreferences("movies")
			preferences.isLoaded shouldBe false
			preferences[LibraryPreferences.posterScale] = 150

			remote.failing = false
			repository.saveLibraryPreferences(preferences) shouldBe false
			repository.commitLibraryPreferences(preferences)
			advanceUntilIdle()
			remote.updates.shouldBeEmpty()

			// Not kept either: the next use loads the real values
			repository.loadLibraryPreferences("movies").isLoaded shouldBe true
		}
	}

	test("while loading fails every caller shares one store with defaults, a later load fills that same store") {
		runTest {
			val remote = FakeDisplayPreferencesRemote(
				document = displayPreferencesDto(mapOf("PosterScale" to "150", "SomeOtherKey" to "kept")),
				failing = true,
			)
			val repository = repository(remote)

			// The grid and its settings dialog
			val grid = repository.loadLibraryPreferences("movies")
			val dialog = repository.loadLibraryPreferences("movies")
			dialog shouldBeSameInstanceAs grid
			dialog[LibraryPreferences.posterSize] = PosterSize.LARGE
			grid[LibraryPreferences.posterSize] shouldBe PosterSize.LARGE

			// OrNull neither hands it out nor changes it when loading fails again
			repository.loadLibraryPreferencesOrNull("movies").shouldBeNull()
			grid[LibraryPreferences.posterSize] shouldBe PosterSize.LARGE
			grid.isLoaded shouldBe false

			remote.failing = false
			repository.loadLibraryPreferencesOrNull("movies") shouldBeSameInstanceAs grid
			grid.isLoaded shouldBe true
			grid[LibraryPreferences.posterScale] shouldBe 150
			repository.loadLibraryPreferences("movies") shouldBeSameInstanceAs grid

			grid[LibraryPreferences.posterScale] = 120
			repository.saveLibraryPreferences(grid) shouldBe true
			remote.updates.single().second.customPrefs shouldBe mapOf("PosterScale" to "120", "SomeOtherKey" to "kept")
		}
	}

	test("a session change forgets the store with defaults") {
		runTest {
			val remote = FakeDisplayPreferencesRemote(failing = true)
			val repository = repository(remote)
			val before = repository.loadLibraryPreferences("movies")

			repository.onSessionChanged()

			(repository.loadLibraryPreferences("movies") === before) shouldBe false
			remote.failing = false
			repository.loadLibraryPreferences("movies").isLoaded shouldBe true
			before.isLoaded shouldBe false
		}
	}

	test("a fast series of commits runs one save and exactly one more with the newest values, never two at once") {
		runTest {
			val remote = FakeDisplayPreferencesRemote()
			val repository = repository(remote)
			val preferences = repository.loadLibraryPreferences("movies")
			val saves = SaveGate(remote)

			preferences[LibraryPreferences.posterScale] = 110
			repository.commitLibraryPreferences(preferences)
			runCurrent()
			saves.running shouldBe 1

			for (scale in listOf(120, 130, 140)) {
				preferences[LibraryPreferences.posterScale] = scale
				repository.commitLibraryPreferences(preferences)
				runCurrent()
			}

			saves.open()
			advanceUntilIdle()

			saves.maxRunning shouldBe 1
			remote.updates.map { it.second.customPrefs["PosterScale"] } shouldBe listOf("110", "140")
			repository.libraryPreferencesRevision.value shouldBe 4

			// Done: the next change saves again
			preferences[LibraryPreferences.posterScale] = 150
			repository.commitLibraryPreferences(preferences)
			advanceUntilIdle()
			remote.updates.map { it.second.customPrefs["PosterScale"] } shouldBe listOf("110", "140", "150")
		}
	}

	test("saves of different libraries never run at the same time") {
		runTest {
			val remote = FakeDisplayPreferencesRemote()
			val repository = repository(remote)
			val movies = repository.loadLibraryPreferences("movies")
			val shows = repository.loadLibraryPreferences("shows")
			val saves = SaveGate(remote)

			movies[LibraryPreferences.posterScale] = 110
			shows[LibraryPreferences.posterScale] = 120
			repository.commitLibraryPreferences(movies)
			repository.commitLibraryPreferences(shows)
			runCurrent()
			saves.running shouldBe 1

			saves.open()
			advanceUntilIdle()
			saves.maxRunning shouldBe 1
			remote.updates.map { it.first } shouldBe listOf("movies", "shows")
		}
	}

	test("a commit survives the end of the screen that asked for it") {
		runTest {
			val remote = FakeDisplayPreferencesRemote()
			val repository = repository(remote)
			val preferences = repository.loadLibraryPreferences("movies")
			val saves = SaveGate(remote)

			val screen = launch {
				preferences[LibraryPreferences.posterScale] = 80
				repository.commitLibraryPreferences(preferences)
				awaitCancellation()
			}
			runCurrent()
			screen.cancel()

			val dialog = launch {
				preferences[LibraryPreferences.posterScale] = 90
				repository.saveLibraryPreferences(preferences)
			}
			runCurrent()
			dialog.cancel()

			saves.open()
			advanceUntilIdle()
			remote.updates.map { it.second.customPrefs["PosterScale"] } shouldBe listOf("80", "90")
		}
	}

	test("a setting on the server is saved although its screen closes in the same moment") {
		runTest {
			val remote = FakeDisplayPreferencesRemote()
			val settings = LiveTvPreferences(mockk(relaxed = true)).apply { this.remote = remote }
			settings.update()
			val repository = repository(remote, liveTvPreferences = settings)
			val saves = SaveGate(remote)

			val screen = launch {
				val favorites = StoredState(mutableStateOf(settings[LiveTvPreferences.favsAtTop])) {
					settings[LiveTvPreferences.favsAtTop] = it
					repository.commit(settings)
				}
				favorites.value = !favorites.value
				awaitCancellation()
			}
			runCurrent()
			screen.cancel()

			saves.open()
			advanceUntilIdle()
			remote.updates.map { it.second.customPrefs[LiveTvPreferences.favsAtTop.key] } shouldBe
				listOf((!LiveTvPreferences.favsAtTop.defaultValue).toString())
		}
	}

	test("a setting is stored in the moment it is set, once per change") {
		val stored = mutableListOf<Int>()
		val state = StoredState(mutableStateOf(1)) { stored += it }
		state.value = 1
		state.value = 2
		val (_, set) = state
		set(3)
		stored shouldBe listOf(2, 3)
		state.value shouldBe 3
	}

	test("saveLibraryPreferences reports whether the server took the values") {
		runTest {
			val remote = FakeDisplayPreferencesRemote()
			val repository = repository(remote)
			val preferences = repository.loadLibraryPreferences("movies")

			preferences[LibraryPreferences.posterScale] = 110
			repository.saveLibraryPreferences(preferences) shouldBe true
			preferences[LibraryPreferences.posterScale] = 120
			remote.failing = true
			repository.saveLibraryPreferences(preferences) shouldBe false
		}
	}

	test("a session change forgets the loaded libraries") {
		runTest {
			val remote = FakeDisplayPreferencesRemote()
			val repository = repository(remote)
			val before = repository.loadLibraryPreferences("movies")

			repository.onSessionChanged()

			val after = repository.loadLibraryPreferences("movies")
			(after === before) shouldBe false
			remote.gets shouldBe listOf("movies", "movies")
		}
	}

	test("live TV and user settings that failed to load at sign in are loaded again later") {
		runTest {
			val remote = FakeDisplayPreferencesRemote(document = displayPreferencesDto(mapOf("guide-indicator-hd" to "true")))
			val liveTv = LiveTvPreferences(mockk(relaxed = true)).also { it.remote = remote }
			val userSettings = UserSettingPreferences(mockk(relaxed = true)).also { it.remote = remote }
			val repository = repository(remote, liveTvPreferences = liveTv, userSettingPreferences = userSettings)

			remote.failing = true
			repository.onSessionChanged()
			liveTv.isLoaded shouldBe false
			userSettings.isLoaded shouldBe false

			// Still offline at the first retry
			advanceTimeBy(10.seconds)
			runCurrent()
			remote.gets shouldBe listOf("livetv", "usersettings", "livetv", "usersettings")
			repository.sessionStoresArrived.value shouldBe 0

			remote.failing = false
			advanceUntilIdle()
			repository.sessionStoresArrived.value shouldBe 1
			liveTv.isLoaded shouldBe true
			userSettings.isLoaded shouldBe true
			liveTv[LiveTvPreferences.showHDIndicator] shouldBe true
			// Loaded: no further requests
			remote.gets.size shouldBe 6

			liveTv[LiveTvPreferences.showHDIndicator] = false
			liveTv.commit() shouldBe true
		}
	}

	test("retries of live TV and user settings stop after a while and with the next session change") {
		runTest {
			val remote = FakeDisplayPreferencesRemote(failing = true)
			val liveTv = LiveTvPreferences(mockk(relaxed = true)).also { it.remote = remote }
			val userSettings = UserSettingPreferences(mockk(relaxed = true)).also { it.remote = remote }
			val repository = repository(remote, liveTvPreferences = liveTv, userSettingPreferences = userSettings)

			repository.onSessionChanged()
			advanceUntilIdle()
			// The load at sign in and five retries, each for both stores
			remote.gets.size shouldBe 12

			remote.gets.clear()
			repository.onSessionChanged()
			advanceTimeBy(15.seconds)
			runCurrent()
			repository.onSessionChanged()
			advanceTimeBy(45.seconds)
			runCurrent()
			// Each session change loads once and its own retries follow after 10 and 40 s; those of the earlier session
			// (next one 40 s after it) are gone
			remote.gets.size shouldBe 2 + 2 + 2 + 2 + 2
		}
	}

	test("a store loaded at sign in isn't loaded again") {
		runTest {
			val remote = FakeDisplayPreferencesRemote()
			val liveTv = LiveTvPreferences(mockk(relaxed = true)).also { it.remote = remote }
			val userSettings = UserSettingPreferences(mockk(relaxed = true)).also { it.remote = remote }
			val repository = repository(remote, liveTvPreferences = liveTv, userSettingPreferences = userSettings)

			repository.onSessionChanged()
			advanceUntilIdle()
			remote.gets shouldBe listOf("livetv", "usersettings")
		}
	}

	test("saves still pending when the user switches never reach the account of the next user") {
		runTest {
			val remote = FakeDisplayPreferencesRemote()
			val repository = repository(remote)
			val preferences = repository.loadLibraryPreferences("movies")
			val saves = SaveGate(remote)

			preferences[LibraryPreferences.posterScale] = 110
			repository.commitLibraryPreferences(preferences)
			runCurrent()
			preferences[LibraryPreferences.posterScale] = 120
			repository.commitLibraryPreferences(preferences)
			runCurrent()

			// The new token is in place before onSessionChanged runs
			remote.session = "user-b"
			saves.open()
			advanceUntilIdle()

			remote.updates.map { it.second.customPrefs["PosterScale"] } shouldBe listOf("110")
		}
	}
})
