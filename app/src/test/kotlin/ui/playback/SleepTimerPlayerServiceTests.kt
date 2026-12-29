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
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.PlayerState
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamContainer
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import java.time.Instant
import java.util.UUID
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * An entry of [type] as the app queues it: videos from the video player screen (with stream options) unless [fromMusicPath], music
 * always from the music path.
 */
private fun queueEntry(
	type: BaseItemKind,
	mediaType: MediaType,
	fromMusicPath: Boolean = mediaType == MediaType.AUDIO,
) = QueueEntry().also {
	it.baseItem = BaseItemDto(id = UUID.randomUUID(), type = type, mediaType = mediaType)
	if (!fromMusicPath) it.streamOptions = StreamOptions()
}

class SleepTimerPlayerServiceTests : FunSpec({
	val start = Instant.parse("2026-12-21T21:00:00Z")

	class Setup(playState: PlayState) {
		var now: Instant = start
		var expired = 0
		val playState = MutableStateFlow(playState)
		val player = mockk<PlayerState>(relaxed = true).also { every { it.playState } returns this.playState }
		val episode = queueEntry(BaseItemKind.EPISODE, MediaType.VIDEO)
		val service = SleepTimerPlayerService(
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
		val track = queueEntry(BaseItemKind.AUDIO, MediaType.AUDIO)
		val episode = queueEntry(BaseItemKind.EPISODE, MediaType.VIDEO)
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
			val track = queueEntry(BaseItemKind.AUDIO, MediaType.AUDIO)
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

	test("a video from a mixed music list is left alone too, whatever the switch for the new video player says") {
		// Before the rewrite the music path never consumed the timer, whatever it played
		val setup = Setup(PlayState.PLAYING)
		val clip = queueEntry(BaseItemKind.MUSIC_VIDEO, MediaType.VIDEO, fromMusicPath = true)
		val episode = queueEntry(BaseItemKind.EPISODE, MediaType.VIDEO, fromMusicPath = true)
		SleepTimer.start(30, start)

		setup.now = start.plusSeconds(30 * 60)
		setup.service.checkProgress(setup.player, clip) shouldBe false
		setup.service.checkProgress(setup.player, episode) shouldBe false
		setup.service.checkProgress(setup.player, null) shouldBe false
		verify(exactly = 0) { setup.player.pause() }
		setup.expired shouldBe 0
		SleepTimer.isActive shouldBe true
	}

	test("a music video from the video player screen is paused") {
		val setup = Setup(PlayState.PLAYING)
		val clip = queueEntry(BaseItemKind.MUSIC_VIDEO, MediaType.VIDEO)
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
		SleepTimer.consumeAtEndOf(episode) shouldBe true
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
	class Setup {
		val events = MutableSharedFlow<PlayerBackendEvent>(extraBufferCapacity = 16)
		private val player = mockk<PlayerState>().also { every { it.backendEvents } returns events }
		private val manager = mockk<PlaybackManager>().also { every { it.state } returns player }
		private val preferences = mockk<UserPreferences>().also {
			every { it[UserPreferences.screensaverInAppEnabled] } returns false
			// Two uninterrupted episodes or one hour
			every { it[UserPreferences.stillWatchingBehavior] } returns StillWatchingBehavior.SHORT
		}
		val parts = mutableSetOf<UUID?>()
		val tracker = InteractionTrackerViewModel(preferences, manager, parts::contains)

		fun entry(type: BaseItemKind, mediaType: MediaType, fromMusicPath: Boolean = mediaType == MediaType.AUDIO) =
			queueEntry(type, mediaType, fromMusicPath)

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

	test("the screensaver also starts after an activity that held the tracker was finished") {
		val main = UnconfinedTestDispatcher()
		Dispatchers.setMain(main)
		val preferences = mockk<UserPreferences>().also {
			every { it[UserPreferences.screensaverInAppEnabled] } returns true
			every { it[UserPreferences.screensaverInAppTimeout] } returns 30_000L
		}
		val tracker = InteractionTrackerViewModel(preferences, playbackManager = null)

		// The activity is finished (back on the home screen), the process and its singletons stay
		ViewModelStore().apply { put("tracker", tracker) }.clear()

		tracker.notifyInteraction(canCancel = false, userInitiated = true)
		main.scheduler.advanceTimeBy(29_000)
		tracker.visible.value shouldBe false
		main.scheduler.advanceTimeBy(2_000)
		tracker.visible.value shouldBe true
		tracker.notifyInteraction(canCancel = true, userInitiated = true)
		tracker.visible.value shouldBe false
	}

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

	test("an episode in two files counts once") {
		val setup = Setup()
		val (first, second) = List(2) { setup.entry(BaseItemKind.EPISODE, MediaType.VIDEO) }
		setup.parts += second.baseItem?.id
		setup.watch(first)
		setup.tracker.getShowStillWatchingAfter(20.minutes, second.baseItem?.id) shouldBe false
		setup.watch(second)
		setup.tracker.getShowStillWatching() shouldBe false
		setup.tracker.getShowStillWatchingAfter(1.minutes) shouldBe true
	}

	test("still watching is known ahead while the item that makes it due plays") {
		val setup = Setup()
		setup.tracker.getShowStillWatchingAfter(20.minutes) shouldBe false
		setup.tracker.getShowStillWatchingAfter(60.minutes) shouldBe true

		setup.watch(setup.entry(BaseItemKind.EPISODE, MediaType.VIDEO))
		setup.playState(setup.entry(BaseItemKind.EPISODE, MediaType.VIDEO), PlayState.PLAYING)
		setup.tracker.getShowStillWatching() shouldBe false
		setup.tracker.getShowStillWatchingAfter(20.minutes) shouldBe true

		// An episode the user interacted with does not count
		setup.tracker.notifyInteraction(canCancel = true, userInitiated = true)
		setup.tracker.getShowStillWatchingAfter(20.minutes) shouldBe false
	}

	test("audio does not count") {
		val setup = Setup()

		repeat(3) { setup.watch(setup.entry(BaseItemKind.AUDIO, MediaType.AUDIO)) }
		setup.tracker.getShowStillWatching() shouldBe false
	}

	test("videos from a mixed music list do not count, whatever the switch for the new video player says") {
		// PlaybackLauncher sends the whole list to the music path once one item is audio; the tracker never saw that path before
		val setup = Setup()

		setup.watch(setup.entry(BaseItemKind.AUDIO, MediaType.AUDIO))
		repeat(3) { setup.watch(setup.entry(BaseItemKind.EPISODE, MediaType.VIDEO, fromMusicPath = true)) }
		setup.watch(setup.entry(BaseItemKind.MUSIC_VIDEO, MediaType.VIDEO, fromMusicPath = true))
		setup.tracker.getShowStillWatching() shouldBe false
	}

	test("videos from the video player screen count after music") {
		val setup = Setup()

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
