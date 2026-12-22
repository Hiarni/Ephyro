package org.jellyfin.androidtv.ui.playback

import androidx.lifecycle.ViewModelStore
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.StillWatchingBehavior
import org.jellyfin.androidtv.ui.InteractionTrackerViewModel
import org.jellyfin.androidtv.ui.playback.rewrite.SleepTimerPlayerService
import org.jellyfin.androidtv.ui.playback.rewrite.isMusicPath
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.PlayerState
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamContainer
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import java.time.Instant
import java.util.UUID
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class SleepTimerPlayerServiceTests : FunSpec({
	val start = Instant.parse("2026-12-21T21:00:00Z")

	class Setup(playState: PlayState, newVideoPlayerEnabled: Boolean = true) {
		var now: Instant = start
		var expired = 0
		val playState = MutableStateFlow(playState)
		val player = mockk<PlayerState>(relaxed = true).also { every { it.playState } returns this.playState }
		val episode = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE, mediaType = MediaType.VIDEO)
		val service = SleepTimerPlayerService(
			isMusicPath = { item -> isMusicPath(item, newVideoPlayerEnabled) },
			onExpired = { expired++ },
			clock = { now },
			mainContext = EmptyCoroutineContext,
		)
	}

	afterTest { SleepTimer.clear() }

	test("pauses exactly once when the time is up") {
		val setup = Setup(PlayState.PLAYING)
		SleepTimer.start(30, start)

		setup.now = start.plusSeconds(30 * 60)
		setup.service.checkProgress(setup.player, setup.episode) shouldBe true
		setup.now = start.plusSeconds(30 * 60 + 1)
		setup.service.checkProgress(setup.player, setup.episode) shouldBe false

		verify(exactly = 1) { setup.player.pause() }
		verify(exactly = 0) { setup.player.stop() }
		setup.expired shouldBe 1
		SleepTimer.isActive shouldBe false
	}

	test("does nothing before the time is up") {
		val setup = Setup(PlayState.PLAYING)
		SleepTimer.start(30, start)

		setup.now = start.plusSeconds(29 * 60)
		setup.service.checkProgress(setup.player, setup.episode) shouldBe false

		verify(exactly = 0) { setup.player.pause() }
		setup.expired shouldBe 0
		SleepTimer.isActive shouldBe true
	}

	test("does nothing without a timer or while not playing") {
		val setup = Setup(PlayState.PLAYING)
		setup.service.checkProgress(setup.player, setup.episode) shouldBe false

		SleepTimer.start(15, start)
		setup.now = start.plusSeconds(15 * 60)
		setup.playState.value = PlayState.PAUSED
		setup.service.checkProgress(setup.player, setup.episode) shouldBe false

		verify(exactly = 0) { setup.player.pause() }
		setup.expired shouldBe 0
		SleepTimer.isActive shouldBe true
	}

	test("music is never paused and leaves the timer for the next video") {
		val setup = Setup(PlayState.PLAYING)
		val track = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.AUDIO, mediaType = MediaType.AUDIO)
		val episode = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE, mediaType = MediaType.VIDEO)
		SleepTimer.start(30, start)

		setup.now = start.plusSeconds(30 * 60)
		setup.service.checkProgress(setup.player, track) shouldBe false
		verify(exactly = 0) { setup.player.pause() }
		setup.expired shouldBe 0
		SleepTimer.isActive shouldBe true

		setup.service.checkProgress(setup.player, episode) shouldBe true
		verify(exactly = 1) { setup.player.pause() }
	}

	test("the ticker leaves playing music alone") {
		runTest {
			val setup = Setup(PlayState.PLAYING)
			val track = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.AUDIO, mediaType = MediaType.AUDIO)
			SleepTimer.start(15, start)
			setup.now = start.plusSeconds(15 * 60)

			val ticker = launch { setup.service.runTicker(setup.player) { track } }
			advanceTimeBy(1.minutes)
			runCurrent()

			setup.expired shouldBe 0
			verify(exactly = 0) { setup.player.pause() }
			SleepTimer.isActive shouldBe true
			ticker.cancel()
		}
	}

	test("with the new video player switched off a video from a mixed music list is left alone too") {
		// Before the rewrite the music path never consumed the timer, whatever it played
		val setup = Setup(PlayState.PLAYING, newVideoPlayerEnabled = false)
		val clip = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MUSIC_VIDEO, mediaType = MediaType.VIDEO)
		SleepTimer.start(30, start)

		setup.now = start.plusSeconds(30 * 60)
		setup.service.checkProgress(setup.player, clip) shouldBe false
		setup.service.checkProgress(setup.player, setup.episode) shouldBe false
		setup.service.checkProgress(setup.player, null) shouldBe false
		verify(exactly = 0) { setup.player.pause() }
		setup.expired shouldBe 0
		SleepTimer.isActive shouldBe true
	}

	test("with the new video player switched on a video from a mixed music list is paused") {
		val setup = Setup(PlayState.PLAYING, newVideoPlayerEnabled = true)
		val clip = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MUSIC_VIDEO, mediaType = MediaType.VIDEO)
		SleepTimer.start(30, start)

		setup.now = start.plusSeconds(30 * 60)
		setup.service.checkProgress(setup.player, clip) shouldBe true
		verify(exactly = 1) { setup.player.pause() }
	}

	test("end of item is left to the end-of-item handling") {
		val setup = Setup(PlayState.PLAYING)
		val episode = UUID.randomUUID()
		SleepTimer.stopAtEndOf(episode)

		setup.service.checkProgress(setup.player, setup.episode) shouldBe false
		SleepTimer.isActive shouldBe true
		setup.service.consumeAtEndOf(episode) shouldBe true
		verify(exactly = 0) { setup.player.pause() }
	}

	test("the ticker only checks while playing") {
		runTest {
			val setup = Setup(PlayState.PAUSED)
			SleepTimer.start(15, start)
			setup.now = start.plusSeconds(15 * 60)

			val ticker = launch { setup.service.runTicker(setup.player) { setup.episode } }
			advanceTimeBy(1.minutes)
			runCurrent()
			setup.expired shouldBe 0

			setup.playState.value = PlayState.PLAYING
			runCurrent()
			advanceTimeBy(1.seconds)
			runCurrent()
			setup.expired shouldBe 1
			verify(exactly = 1) { setup.player.pause() }

			advanceTimeBy(1.minutes)
			runCurrent()
			setup.expired shouldBe 1
			ticker.cancel()
		}
	}
})

/**
 * "Still watching" counting of the new player, which reports nothing itself (see [InteractionTrackerViewModel]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class InteractionTrackerNewPlayerTests : FunSpec({
	class Setup(newVideoPlayerEnabled: Boolean = true) {
		val events = MutableSharedFlow<PlayerBackendEvent>(extraBufferCapacity = 16)
		private val player = mockk<PlayerState>().also { every { it.backendEvents } returns events }
		private val manager = mockk<PlaybackManager>().also { every { it.state } returns player }
		private val preferences = mockk<UserPreferences>().also {
			every { it[UserPreferences.screensaverInAppEnabled] } returns false
			// Two uninterrupted episodes or one hour
			every { it[UserPreferences.stillWatchingBehavior] } returns StillWatchingBehavior.SHORT
			every { it[UserPreferences.playbackRewriteVideoEnabled] } returns newVideoPlayerEnabled
		}
		val tracker = InteractionTrackerViewModel(preferences, PlaybackControllerContainer(), manager)

		fun entry(type: BaseItemKind, mediaType: MediaType) = QueueEntry().also {
			it.baseItem = BaseItemDto(id = UUID.randomUUID(), type = type, mediaType = mediaType)
		}

		private fun stream(entry: QueueEntry) = PlayableMediaStream(
			identifier = "stream",
			conversionMethod = MediaConversionMethod.None,
			container = MediaStreamContainer(format = "mkv"),
			tracks = emptyList(),
			queueEntry = entry,
			url = "",
		)

		fun playState(entry: QueueEntry, state: PlayState) {
			events.tryEmit(PlayerBackendEvent.PlayStateChanged(state, stream(entry), Duration.ZERO)) shouldBe true
		}

		fun ended(entry: QueueEntry, position: Duration) {
			events.tryEmit(PlayerBackendEvent.MediaStreamEnded(stream(entry), position)) shouldBe true
		}

		fun watch(entry: QueueEntry) {
			playState(entry, PlayState.PLAYING)
			ended(entry, 20.minutes)
		}
	}

	beforeTest { Dispatchers.setMain(UnconfinedTestDispatcher()) }
	afterTest { Dispatchers.resetMain() }

	test("an episode that ends on its own counts exactly once") {
		val setup = Setup()
		val episode = setup.entry(BaseItemKind.EPISODE, MediaType.VIDEO)

		setup.playState(episode, PlayState.PLAYING)
		setup.playState(episode, PlayState.PAUSED)
		setup.playState(episode, PlayState.PLAYING)
		setup.ended(episode, 20.minutes)
		setup.tracker.getShowStillWatching() shouldBe false

		setup.watch(setup.entry(BaseItemKind.EPISODE, MediaType.VIDEO))
		setup.tracker.getShowStillWatching() shouldBe true
	}

	test("audio does not count") {
		val setup = Setup()

		repeat(3) { setup.watch(setup.entry(BaseItemKind.AUDIO, MediaType.AUDIO)) }
		setup.tracker.getShowStillWatching() shouldBe false
	}

	test("with the new video player switched off videos from a mixed music list do not count") {
		// PlaybackLauncher sends the whole list to the music path once one item is audio; the tracker never saw that path before
		val setup = Setup(newVideoPlayerEnabled = false)

		setup.watch(setup.entry(BaseItemKind.AUDIO, MediaType.AUDIO))
		repeat(3) { setup.watch(setup.entry(BaseItemKind.EPISODE, MediaType.VIDEO)) }
		setup.watch(setup.entry(BaseItemKind.MUSIC_VIDEO, MediaType.VIDEO))
		setup.tracker.getShowStillWatching() shouldBe false
	}

	test("with the new video player switched on videos from a mixed music list count") {
		val setup = Setup(newVideoPlayerEnabled = true)

		setup.watch(setup.entry(BaseItemKind.AUDIO, MediaType.AUDIO))
		setup.watch(setup.entry(BaseItemKind.EPISODE, MediaType.VIDEO))
		setup.watch(setup.entry(BaseItemKind.EPISODE, MediaType.VIDEO))
		setup.tracker.getShowStillWatching() shouldBe true
	}

	test("keeps counting after an activity's view model store cleared the shared tracker") {
		val setup = Setup()
		ViewModelStore().apply {
			put("tracker", setup.tracker)
			clear()
		}

		setup.watch(setup.entry(BaseItemKind.EPISODE, MediaType.VIDEO))
		setup.watch(setup.entry(BaseItemKind.EPISODE, MediaType.VIDEO))
		setup.tracker.getShowStillWatching() shouldBe true
	}
})
