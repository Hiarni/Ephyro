package org.jellyfin.playback.jellyfin.seek

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.plugin.SeekKind
import org.jellyfin.playback.jellyfin.TestPlayer
import org.jellyfin.playback.jellyfin.mediastream.StreamRestartService
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.playback.jellyfin.testStream
import org.jellyfin.playback.jellyfin.videoEntry
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.extensions.inWholeTicks
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private val duration = 90.minutes

private fun decide(
	target: Duration,
	kind: SeekKind = SeekKind.ABSOLUTE,
	seekable: Boolean? = true,
	method: MediaConversionMethod = MediaConversionMethod.Transcode,
	duration: Duration? = org.jellyfin.playback.jellyfin.seek.duration,
) = decideSeek(target, kind, duration, seekable, method)

class SeekServiceTests : FunSpec({
	lateinit var job: Job

	beforeTest { job = Job() }
	afterTest { job.cancel() }

	fun setup(seekable: Boolean?): Pair<TestPlayer, SeekService> {
		val player = TestPlayer(job)
		every { player.backend.isSeekable() } returns seekable
		val restarts = player.start(StreamRestartService(Dispatchers.Unconfined))
		return player to player.start(SeekService(restarts, Dispatchers.Unconfined))
	}

	test("the player seeks when it can, or does not know yet") {
		decide(10.minutes) shouldBe SeekDecision.Seek(10.minutes)
		decide(10.minutes, seekable = null) shouldBe SeekDecision.Seek(10.minutes)
		decide(-10.seconds) shouldBe SeekDecision.Seek(Duration.ZERO)
	}

	test("what is not seekable is requested again from the target on") {
		decide(10.minutes, seekable = false) shouldBe SeekDecision.ReResolve(10.minutes)
		decide(10.minutes, seekable = false, method = MediaConversionMethod.Remux) shouldBe SeekDecision.ReResolve(10.minutes)
		decide(10.minutes, seekable = false, method = MediaConversionMethod.None) shouldBe SeekDecision.ReResolve(10.minutes)
		decide(Duration.ZERO, seekable = false, method = MediaConversionMethod.None) shouldBe SeekDecision.Seek(Duration.ZERO)
	}

	test("a file without an index that may not be converted plays on instead of starting over") {
		fun file(target: Duration) = decideSeek(target, SeekKind.ABSOLUTE, duration, false, MediaConversionMethod.None, mayConvert = false)
		file(10.minutes) shouldBe SeekDecision.Stay
		file(Duration.ZERO) shouldBe SeekDecision.Seek(Duration.ZERO)
	}

	test("only a skip goes on with the next item, from 100 ms before the end") {
		decide(duration - 100.milliseconds, SeekKind.SKIP) shouldBe SeekDecision.Next
		decide(duration - 100.milliseconds, SeekKind.SKIP, seekable = false) shouldBe SeekDecision.Next
		decide(duration - 101.milliseconds, SeekKind.SKIP) shouldBe SeekDecision.Seek(duration - 101.milliseconds)
		decide(duration - 100.milliseconds) shouldBe SeekDecision.Seek(duration - 100.milliseconds)
	}

	test("a seek ends at the end, fast forward one second before it") {
		decide(duration + 5.minutes) shouldBe SeekDecision.Seek(duration)
		decide(duration, SeekKind.RELATIVE) shouldBe SeekDecision.Seek(duration - 1.seconds)
		decide(duration - 1.milliseconds, SeekKind.RELATIVE) shouldBe SeekDecision.Seek(duration - 1.milliseconds)
		decide(1.seconds, SeekKind.RELATIVE, duration = 500.milliseconds) shouldBe SeekDecision.Seek(Duration.ZERO)
		decide(200.minutes, SeekKind.SKIP, duration = null) shouldBe SeekDecision.Seek(200.minutes)
	}

	test("a transcode is restarted at the target") {
		val (player, seeks) = setup(seekable = false)
		val entry = videoEntry()
		player.play(testStream(entry, MediaConversionMethod.Transcode))

		seeks.onSeek(30.minutes, SeekKind.ABSOLUTE) shouldBe true

		entry.streamOptions?.startTicks shouldBe 30.minutes.inWholeTicks
		player.refreshes.single().seekTo() shouldBe 30.minutes
		verify(exactly = 0) { player.backend.seekTo(any()) }
	}

	test("a file without an index is repacked by the server from the target on") {
		val (player, seeks) = setup(seekable = false)
		val entry = videoEntry()
		player.play(testStream(entry))

		seeks.onSeek(30.minutes, SeekKind.ABSOLUTE) shouldBe true

		entry.streamOptions shouldBe StreamOptions(startTicks = 30.minutes.inWholeTicks, enableDirectPlay = false)
		player.refreshes.single().seekTo() shouldBe 30.minutes
		verify(exactly = 0) { player.backend.seekTo(any()) }
	}

	test("the file plays on with its options when the server may not repack it, also after two seeks") {
		val (player, seeks) = setup(seekable = false)
		val entry = videoEntry()
		player.play(testStream(entry))
		val before = entry.streamOptions

		seeks.onSeek(30.minutes, SeekKind.ABSOLUTE)
		seeks.onSeek(40.minutes, SeekKind.ABSOLUTE)
		player.refreshes.map { it.keepOld } shouldBe listOf(true, true)
		player.refreshes.first().done.complete(false)
		entry.streamOptions?.enableDirectPlay shouldBe false
		player.refreshes.last().done.complete(false)

		entry.streamOptions shouldBe before
	}

	test("resuming a file without an index works too, once the player knows that it can't seek") {
		val (player, _) = setup(seekable = false)
		player.awaitStreamCollector()
		val entry = videoEntry(options = StreamOptions(startTicks = 20.minutes.inWholeTicks))
		player.play(testStream(entry))
		player.refreshes.single().seekTo() shouldBe 20.minutes
		entry.streamOptions?.enableDirectPlay shouldBe false

		// Where it was to go on is not lost, also when the file comes again from an earlier position
		entry.missedStart shouldBe 20.minutes
		entry.streamOptions = StreamOptions(startTicks = 10.minutes.inWholeTicks)
		player.play(testStream(entry, identifier = "again"))
		entry.missedStart shouldBe 20.minutes
		player.refreshes.clear()

		// From the beginning there is nothing to make up for
		player.play(testStream(videoEntry(), identifier = "other"))
		player.refreshes.size shouldBe 0
	}

	test("a file the player can seek in misses no start") {
		val (player, _) = setup(seekable = true)
		player.awaitStreamCollector()
		val entry = videoEntry(options = StreamOptions(startTicks = 20.minutes.inWholeTicks))
		player.play(testStream(entry))
		entry.missedStart shouldBe null
	}

	test("the end of a skipped part at the end of the item ends the item") {
		val (player, seeks) = setup(seekable = true)
		player.play(testStream(videoEntry()))

		seeks.onSeek(90.minutes, SeekKind.SKIP) shouldBe true

		verify(exactly = 1) { player.backend.endItem() }
		verify(exactly = 0) { player.backend.seekTo(any()) }
	}

	test("music, live TV and an entry that is not in the player yet are left to the player") {
		val (player, seeks) = setup(seekable = false)

		seeks.onSeek(1.minutes, SeekKind.ABSOLUTE) shouldBe false
		player.play(testStream(videoEntry(options = null), MediaConversionMethod.Transcode))
		seeks.onSeek(1.minutes, SeekKind.ABSOLUTE) shouldBe false
		player.play(testStream(videoEntry(BaseItemKind.TV_CHANNEL), MediaConversionMethod.Transcode))
		seeks.onSeek(1.minutes, SeekKind.ABSOLUTE) shouldBe false
		player.play(testStream(videoEntry(), MediaConversionMethod.Transcode))
		player.entry.value = videoEntry()
		seeks.onSeek(1.minutes, SeekKind.ABSOLUTE) shouldBe false
		player.refreshes.shouldBeEmpty()
	}
})
