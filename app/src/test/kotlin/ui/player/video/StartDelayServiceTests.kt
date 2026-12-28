package org.jellyfin.androidtv.ui.player.video

import io.kotest.core.spec.style.FunSpec
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.PlayerState
import org.jellyfin.playback.core.backend.PlayerBackend
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamContainer
import org.jellyfin.playback.core.mediastream.MediaStreamService
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.mediastream.StartDelayService
import org.jellyfin.playback.core.plugin.PlayerService
import org.jellyfin.playback.core.queue.QueueEntry
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers

@OptIn(ExperimentalCoroutinesApi::class)
class StartDelayServiceTests : FunSpec({
	class Setup(scope: TestScope, delay: Duration) {
		val stream = MutableStateFlow<PlayableMediaStream?>(null)
		val backend = mockk<PlayerBackend>(relaxed = true)
		val job = Job()
		private val streamService = mockk<MediaStreamService> { every { currentStream } returns stream }
		private val manager = mockk<PlaybackManager> {
			every { backend } returns this@Setup.backend
			every { getService(MediaStreamService::class) } returns streamService
		}
		val service = StartDelayService({ delay }, UnconfinedTestDispatcher(scope.testScheduler)).also { service ->
			// Internal to the core module, called like the playback manager does
			PlayerService::class.java.methods.single { it.name.startsWith("initialize") }
				.invoke(service, manager, mockk<PlayerState>(), job + Dispatchers.Unconfined)
		}

		suspend fun started() = apply { stream.subscriptionCount.first { it > 0 } }

		fun play(name: String) {
			stream.value = PlayableMediaStream(
				identifier = name,
				conversionMethod = MediaConversionMethod.None,
				container = MediaStreamContainer("mkv"),
				tracks = emptyList(),
				queueEntry = QueueEntry(),
				url = "",
			)
		}
	}

	fun delayTest(delay: Duration, block: suspend TestScope.(Setup) -> Unit) = runTest {
		val setup = Setup(this, delay).started()
		block(setup)
		setup.job.cancel()
	}

	test("a stream is held and starts after the delay") {
		delayTest(3.seconds) { setup ->
			setup.play("a")
			verify(exactly = 1) { setup.backend.pause() }

			advanceTimeBy(2.seconds)
			verify(exactly = 0) { setup.backend.play() }
			advanceTimeBy(1.1.seconds)
			verify(exactly = 1) { setup.backend.play() }
		}
	}

	test("without a delay nothing is held") {
		delayTest(Duration.ZERO) { setup ->
			setup.play("a")
			advanceTimeBy(1.seconds)
			verify(exactly = 0) { setup.backend.pause() }
			verify(exactly = 0) { setup.backend.play() }
		}
	}

	test("leaving the stream ends the wait, the next one waits for itself") {
		delayTest(3.seconds) { setup ->
			setup.play("a")
			advanceTimeBy(2.seconds)
			setup.play("b")
			advanceTimeBy(2.seconds)
			verify(exactly = 0) { setup.backend.play() }
			advanceTimeBy(1.1.seconds)
			verify(exactly = 1) { setup.backend.play() }
		}
	}

	test("a stop or a pause while waiting is not overridden") {
		delayTest(3.seconds) { setup ->
			setup.play("a")
			setup.stream.value = null
			advanceTimeBy(5.seconds)

			setup.play("b")
			setup.service.onPlayPause()
			advanceTimeBy(5.seconds)
			verify(exactly = 0) { setup.backend.play() }
		}
	}
})
