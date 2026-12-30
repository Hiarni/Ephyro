package org.jellyfin.playback.jellyfin.playsession

import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import kotlinx.coroutines.CoroutineScope
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.model.PlaybackOrder
import org.jellyfin.playback.core.model.PositionInfo
import org.jellyfin.playback.core.model.RepeatMode
import org.jellyfin.playback.core.model.VideoSize
import org.jellyfin.playback.jellyfin.TestPlayer
import org.jellyfin.playback.jellyfin.seek.missedStart
import org.jellyfin.playback.jellyfin.testStream
import org.jellyfin.playback.jellyfin.track.TrackSelectionService
import org.jellyfin.playback.jellyfin.videoEntry
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.Response
import org.jellyfin.sdk.api.operations.PlayStateApi
import org.jellyfin.sdk.api.operations.UserLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.PlaybackProgressInfo
import org.jellyfin.sdk.model.api.PlaybackStartInfo
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.jellyfin.sdk.model.extensions.ticks
import java.io.IOException
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class PlaySessionServiceTests : FunSpec({
	fun userData(played: Boolean) =
		UserItemDataDto(played = played, playbackPositionTicks = 0, playCount = 0, isFavorite = false, key = "", itemId = UUID.randomUUID())

	class Setup(val scope: TestScope, job: Job) {
		val reports = mutableListOf<String>()

		/** Holds up the answer to a progress. */
		var wait: CompletableDeferred<Unit>? = null

		/** A stop fails with it. */
		var lost: Exception? = null
		val playState = MutableStateFlow(PlayState.STOPPED)
		val player = TestPlayer(job)
		private val answer = Response(Unit, 204, emptyMap())
		var marksWatched = true

		/** What the server knows of the item after the stop. */
		var played = true
		private val userLibraryApi = mockk<UserLibraryApi> {
			coEvery { getItem(any(), any()) } answers {
				reports += "look"
				Response(BaseItemDto(id = firstArg(), type = BaseItemKind.MOVIE, userData = userData(played)), 200, emptyMap())
			}
		}
		private val playStateApi = mockk<PlayStateApi> {
			coEvery { markUnplayedItem(any(), any()) } answers {
				reports += "unmark"
				Response(userData(false), 200, emptyMap())
			}
			coEvery { reportPlaybackStart(any()) } answers {
				reports += "start ${firstArg<PlaybackStartInfo>().positionTicks?.ticks}"
				answer
			}
			coEvery { reportPlaybackProgress(any()) } coAnswers {
				val info = firstArg<PlaybackProgressInfo>()
				wait?.await()
				reports += "${if (info.isPaused) "paused" else "playing"} ${info.positionTicks?.ticks}"
				answer
			}
			coEvery { reportPlaybackStopped(any()) } answers {
				lost?.let { error ->
					reports += "lost"
					throw error
				}
				reports += "stop ${firstArg<PlaybackStopInfo>().positionTicks?.ticks}"
				answer
			}
		}

		/** The access of the user with [token], whoever is signed in. */
		private fun account(token: String) = mockk<ApiClient> {
			every { accessToken } returns token
			every { getOrCreateApi(UserLibraryApi::class, any()) } returns userLibraryApi
			every { getOrCreateApi(PlayStateApi::class, any()) } returns mockk<PlayStateApi> {
				coEvery { reportPlaybackStopped(any()) } coAnswers {
					playStateApi.reportPlaybackStopped(firstArg<PlaybackStopInfo>())
					reports += "${reports.removeAt(reports.lastIndex)} for $token"
					answer
				}
			}
		}
		var token = "me"
		private val api = mockk<ApiClient> {
			every { baseUrl } returns "http://server"
			every { accessToken } answers { token }
			every { getOrCreateApi(PlayStateApi::class, any()) } returns playStateApi
			every { getOrCreateApi(UserLibraryApi::class, any()) } returns userLibraryApi
		}
		val told = mutableListOf<Boolean>()
		val service: PlaySessionService

		init {
			every { player.state.playState } returns playState
			every { player.state.videoSize } returns MutableStateFlow(VideoSize.EMPTY)
			every { player.state.repeatMode } returns MutableStateFlow(RepeatMode.NONE)
			every { player.state.playbackOrder } returns MutableStateFlow(PlaybackOrder.DEFAULT)
			every { player.manager.getService(TrackSelectionService::class) } returns null
			coEvery { player.queue.peekNext(any<Int>()) } returns emptyList()
			val dispatcher = StandardTestDispatcher(scope.testScheduler)
			service = player.start(PlaySessionService(api, dispatcher, dispatcher, marksWatched = { marksWatched }, accountOf = { account(token) }, lostStops = LostStops(CoroutineScope(dispatcher + job))) { _, known -> told += known })
		}

		fun at(position: Duration) {
			player.position = PositionInfo(active = position, buffer = Duration.ZERO, duration = 90.minutes)
		}

		fun change(state: PlayState, stream: PlayableMediaStream, position: Duration) {
			at(position)
			playState.value = state
			player.events.tryEmit(PlayerBackendEvent.PlayStateChanged(state, stream, position))
			scope.runCurrent()
		}

		fun pass(time: Duration) {
			scope.testScheduler.advanceTimeBy(time)
			scope.runCurrent()
		}
	}

	fun session(block: suspend Setup.() -> Unit) = runTest {
		val job = Job()
		try {
			Setup(this, job).apply { player.awaitEventCollector() }.block()
		} finally {
			job.cancel()
		}
	}

	test("the position is reported while it plays, and less often in a pause") {
		session {
			val stream = testStream(videoEntry())
			player.play(stream)
			change(PlayState.PLAYING, stream, 0.seconds)
			at(5.seconds)
			pass(PROGRESS_INTERVAL)
			at(10.seconds)
			pass(PROGRESS_INTERVAL)
			change(PlayState.PAUSED, stream, 12.seconds)
			pass(PAUSED_PROGRESS_INTERVAL)

			reports shouldContainExactly listOf("start 0s", "playing 5s", "playing 10s", "paused 12s", "paused 12s")
		}
	}

	test("a file that can only play from its beginning keeps the position to resume at, until a later one") {
		session {
			val stream = testStream(videoEntry().also { it.missedStart = 30.minutes })
			player.play(stream)
			change(PlayState.PLAYING, stream, 0.seconds)
			at(5.seconds)
			pass(PROGRESS_INTERVAL)
			change(PlayState.PAUSED, stream, 31.minutes)
			change(PlayState.STOPPED, stream, 10.seconds)
			reports shouldContainExactly listOf("start 30m", "playing 30m", "paused 31m", "stop 30m")
		}
	}

	test("the position to resume at is not lost either when the file never played") {
		session {
			val stream = testStream(videoEntry().also { it.missedStart = 30.minutes })
			player.play(stream)
			change(PlayState.STOPPED, stream, 0.seconds)
			reports shouldContainExactly listOf("stop 30m")
		}
	}

	test("once it was watched to the end it counts from the beginning again") {
		session {
			val entry = videoEntry().also { it.missedStart = 30.minutes }
			val stream = testStream(entry)
			player.play(stream)
			change(PlayState.PLAYING, stream, 0.seconds)
			player.events.tryEmit(PlayerBackendEvent.MediaStreamEnded(stream, 90.minutes))
			scope.runCurrent()
			val again = testStream(entry, identifier = "again")
			player.play(again)
			change(PlayState.PLAYING, again, 0.seconds)
			reports shouldContainExactly listOf("start 30m", "stop 1h 30m", "start 0s")
		}
	}

	test("a converted stream of such a file is where it says") {
		session {
			val stream = testStream(videoEntry().also { it.missedStart = 30.minutes }, MediaConversionMethod.Transcode)
			player.play(stream)
			change(PlayState.PLAYING, stream, 30.minutes)
			change(PlayState.STOPPED, stream, 10.minutes)
			reports shouldContainExactly listOf("start 30m", "stop 10m")
		}
	}

	test("a new stream in a pause is reported as paused, a new entry that still loads is not") {
		session {
			val entry = videoEntry()
			val stream = testStream(entry)
			player.play(stream)
			change(PlayState.PLAYING, stream, 0.seconds)
			change(PlayState.PAUSED, stream, 12.seconds)
			player.events.tryEmit(PlayerBackendEvent.MediaStreamReplaced(stream, 12.seconds))
			val smaller = testStream(entry)
			player.play(smaller)
			change(PlayState.PAUSED, smaller, 12.seconds)
			change(PlayState.PLAYING, smaller, 12.seconds)
			player.events.tryEmit(PlayerBackendEvent.MediaStreamReplaced(smaller, 20.seconds))
			val next = testStream(videoEntry())
			player.play(next)
			change(PlayState.PAUSED, next, 0.seconds)

			reports shouldContainExactly
				listOf("start 0s", "paused 12s", "stop 12s", "start 12s", "paused 12s", "playing 12s", "stop 20s")
		}
	}

	test("nothing is reported before the start and after the stop") {
		session {
			val stream = testStream(videoEntry())
			player.play(stream)
			playState.value = PlayState.PLAYING
			pass(1.minutes)
			reports.shouldBeEmpty()

			change(PlayState.PLAYING, stream, 1.minutes)
			change(PlayState.STOPPED, stream, 1.minutes)
			service.sendUpdateIfActive()
			pass(10.minutes)
			reports shouldContainExactly listOf("start 1m", "stop 1m")
		}
	}

	test("the next entry is not reported under the one before it") {
		session {
			val stream = testStream(videoEntry())
			player.play(stream)
			change(PlayState.PLAYING, stream, 0.seconds)
			player.play(testStream(videoEntry(), identifier = "next"))
			at(1.seconds)
			pass(PROGRESS_INTERVAL)

			reports shouldContainExactly listOf("start 0s")
		}
	}

	fun watch(marksWatched: Boolean, played: Boolean, before: Boolean = false): List<String> {
		val reports = mutableListOf<String>()
		session {
			this.marksWatched = marksWatched
			this.played = played
			val stream = testStream(videoEntry(userData = userData(before)))
			player.play(stream)
			change(PlayState.PLAYING, stream, 0.seconds)
			change(PlayState.STOPPED, stream, 89.minutes)
			reports += this.reports
		}
		return reports
	}

	test("what was watched to the end stays marked, unless that is turned off") {
		watch(marksWatched = true, played = true) shouldContainExactly listOf("start 0s", "stop 1h 29m")
		watch(marksWatched = false, played = true) shouldContainExactly listOf("start 0s", "stop 1h 29m", "look", "unmark")
	}

	test("a film left halfway keeps its position, one watched before keeps its mark") {
		watch(marksWatched = false, played = false) shouldContainExactly listOf("start 0s", "stop 1h 29m", "look")
		watch(marksWatched = false, played = true, before = true) shouldContainExactly listOf("start 0s", "stop 1h 29m")
	}

	fun lost(error: Exception = IOException("away"), then: Setup.(PlayableMediaStream) -> Unit) = session {
		lost = error
		val stream = testStream(videoEntry())
		player.play(stream)
		change(PlayState.PLAYING, stream, 0.seconds)
		change(PlayState.STOPPED, stream, 40.minutes)
		reports shouldContainExactly listOf("start 0s", "lost")
		told shouldContainExactly listOf(false)
		reports.clear()
		then(stream)
	}

	test("a stop the server could not be told is told again until it is through") {
		lost {
			pass(3.seconds)
			reports shouldContainExactly listOf("lost")
			lost = null
			pass(10.minutes)
			reports shouldContainExactly listOf("lost", "stop 40m for me")
			told shouldContainExactly listOf(false, true)
		}
	}

	test("a stop is not told again after a new start, or when the server refused it") {
		lost { stream ->
			lost = null
			change(PlayState.PLAYING, stream, 50.minutes)
			pass(4.seconds)
			reports shouldContainExactly listOf("start 50m")
		}
		lost(InvalidStatusException(404)) {
			pass(10.minutes)
			reports.shouldBeEmpty()
		}
	}

	test("a stop told late goes to the account that watched, also when the next user starts the same title") {
		lost { stream ->
			lost = null
			token = "somebody else"
			change(PlayState.PLAYING, stream, 0.seconds)
			pass(3.seconds)
			reports shouldContainExactly listOf("start 0s", "stop 40m for me")
		}
	}

	test("a stop waits for the progress before it") {
		session {
			val stream = testStream(videoEntry())
			player.play(stream)
			change(PlayState.PLAYING, stream, 0.seconds)
			val answer = CompletableDeferred<Unit>().also { wait = it }
			at(5.seconds)
			pass(PROGRESS_INTERVAL)
			change(PlayState.STOPPED, stream, 6.seconds)
			reports shouldContainExactly listOf("start 0s")

			answer.complete(Unit)
			scope.runCurrent()
			reports shouldContainExactly listOf("start 0s", "playing 5s", "stop 6s")
		}
	}
})
