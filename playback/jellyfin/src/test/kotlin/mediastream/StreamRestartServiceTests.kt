package org.jellyfin.playback.jellyfin.mediastream

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.jellyfin.TestPlayer
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.playback.jellyfin.testStream
import org.jellyfin.playback.jellyfin.videoEntry
import org.jellyfin.sdk.model.extensions.inWholeTicks

class StreamRestartServiceTests : FunSpec({
	lateinit var job: Job

	beforeTest { job = Job() }
	afterTest { job.cancel() }

	fun setup() = TestPlayer(job).let { player -> player to player.start(StreamRestartService(Dispatchers.Unconfined)) }

	test("without a position it goes on where the old stream is when the new one takes over") {
		val (player, restarts) = setup()
		val entry = videoEntry()
		player.play(testStream(entry))

		restarts.restart(entry) { it.copy(audioStreamIndex = 2) } shouldBe true
		entry.streamOptions shouldBe StreamOptions(startTicks = 5.minutes.inWholeTicks, audioStreamIndex = 2)
		restarts.isRestarting(entry) shouldBe true

		player.position = player.position.copy(active = 6.minutes)
		player.refreshes.single().seekTo() shouldBe 6.minutes
		player.refreshes.single().done.complete(true)
		restarts.isRestarting(entry) shouldBe false
	}

	test("several restarts add up and keep the position the first one is heading to") {
		val (player, restarts) = setup()
		val entry = videoEntry()
		player.play(testStream(entry))

		restarts.restart(entry, 20.minutes) { it.copy(audioStreamIndex = 2) }
		restarts.restart(entry) { it.copy(subtitleStreamIndex = 4) }

		entry.streamOptions shouldBe
			StreamOptions(startTicks = 20.minutes.inWholeTicks, audioStreamIndex = 2, subtitleStreamIndex = 4)
		player.refreshes.last().seekTo() shouldBe 20.minutes

		// The first one ends without a stream (outdated), the second is still running
		player.refreshes.first().done.complete(false)
		restarts.isRestarting(entry) shouldBe true
		player.refreshes.last().done.complete(true)
		restarts.isRestarting(entry) shouldBe false
	}

	test("a seek while the new stream is on its way moves its start") {
		val (player, restarts) = setup()
		val entry = videoEntry()
		player.play(testStream(entry))

		restarts.moveTo(entry, 1.minutes)
		restarts.restart(entry, 20.minutes) { it }
		restarts.moveTo(entry, 40.minutes)

		player.refreshes.single().seekTo() shouldBe 40.minutes
	}

	test("a paused video stays paused with its new stream, one that waits for data plays on") {
		for (buffering in listOf(false, true)) {
			val (player, restarts) = setup()
			every { player.state.playState } returns MutableStateFlow(PlayState.PAUSED)
			every { player.state.buffering } returns MutableStateFlow(buffering)
			val entry = videoEntry()
			player.play(testStream(entry))

			restarts.restart(entry) { it }
			player.refreshes.single().seekTo()
			player.refreshes.single().done.complete(true)
			verify(exactly = if (buffering) 0 else 1) { player.state.pause() }
		}
	}

	test("a video held by the start delay is not paused for good") {
		val (player, restarts) = setup()
		every { player.state.playState } returns MutableStateFlow(PlayState.PAUSED)
		every { player.state.buffering } returns MutableStateFlow(false)
		player.startDelay = mockk { every { isWaiting } returns true }
		val entry = videoEntry()
		player.play(testStream(entry))

		restarts.restart(entry) { it }
		player.refreshes.single().seekTo()
		player.refreshes.single().done.complete(true)
		verify(exactly = 0) { player.state.pause() }
	}

	test("before its first stream an entry does not take over the position of the one before") {
		val (player, restarts) = setup()
		player.play(testStream(videoEntry()))
		val entry = videoEntry()
		player.entry.value = entry

		restarts.restart(entry) { it.copy(audioStreamIndex = 2) } shouldBe true
		entry.streamOptions shouldBe StreamOptions(audioStreamIndex = 2)
		player.refreshes.single().seekTo() shouldBe null
	}

	test("nothing happens for an entry that is not current, or music") {
		val (player, restarts) = setup()
		player.play(testStream(videoEntry()))

		restarts.restart(videoEntry()) { it } shouldBe false
		val song = videoEntry(options = null)
		player.play(testStream(song))
		restarts.restart(song) { it } shouldBe false
		player.refreshes.shouldBeEmpty()
	}
})
