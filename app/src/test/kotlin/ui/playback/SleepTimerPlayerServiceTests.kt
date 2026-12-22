package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.ui.playback.rewrite.SleepTimerPlayerService
import org.jellyfin.playback.core.PlayerState
import org.jellyfin.playback.core.model.PlayState
import java.time.Instant
import java.util.UUID
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class SleepTimerPlayerServiceTests : FunSpec({
	val start = Instant.parse("2026-12-21T21:00:00Z")

	class Setup(playState: PlayState) {
		var now: Instant = start
		var expired = 0
		val playState = MutableStateFlow(playState)
		val player = mockk<PlayerState>(relaxed = true).also { every { it.playState } returns this.playState }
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
		setup.service.checkProgress(setup.player) shouldBe true
		setup.now = start.plusSeconds(30 * 60 + 1)
		setup.service.checkProgress(setup.player) shouldBe false

		verify(exactly = 1) { setup.player.pause() }
		verify(exactly = 0) { setup.player.stop() }
		setup.expired shouldBe 1
		SleepTimer.isActive shouldBe false
	}

	test("does nothing before the time is up") {
		val setup = Setup(PlayState.PLAYING)
		SleepTimer.start(30, start)

		setup.now = start.plusSeconds(29 * 60)
		setup.service.checkProgress(setup.player) shouldBe false

		verify(exactly = 0) { setup.player.pause() }
		setup.expired shouldBe 0
		SleepTimer.isActive shouldBe true
	}

	test("does nothing without a timer or while not playing") {
		val setup = Setup(PlayState.PLAYING)
		setup.service.checkProgress(setup.player) shouldBe false

		SleepTimer.start(15, start)
		setup.now = start.plusSeconds(15 * 60)
		setup.playState.value = PlayState.PAUSED
		setup.service.checkProgress(setup.player) shouldBe false

		verify(exactly = 0) { setup.player.pause() }
		setup.expired shouldBe 0
		SleepTimer.isActive shouldBe true
	}

	test("end of item is left to the end-of-item handling") {
		val setup = Setup(PlayState.PLAYING)
		val episode = UUID.randomUUID()
		SleepTimer.stopAtEndOf(episode)

		setup.service.checkProgress(setup.player) shouldBe false
		SleepTimer.isActive shouldBe true
		setup.service.consumeAtEndOf(episode) shouldBe true
		verify(exactly = 0) { setup.player.pause() }
	}

	test("the ticker only checks while playing") {
		runTest {
			val setup = Setup(PlayState.PAUSED)
			SleepTimer.start(15, start)
			setup.now = start.plusSeconds(15 * 60)

			val ticker = launch { setup.service.runTicker(setup.player) }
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
