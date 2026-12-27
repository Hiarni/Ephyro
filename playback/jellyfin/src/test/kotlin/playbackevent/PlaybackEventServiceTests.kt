package org.jellyfin.playback.jellyfin.playbackevent

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.jellyfin.TestPlayer
import org.jellyfin.playback.jellyfin.mediastream.MissingItemException
import org.jellyfin.playback.jellyfin.mediastream.PlaybackInfoException
import org.jellyfin.playback.jellyfin.mediastream.StreamRestartService
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.TranscodePolicy
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.playback.jellyfin.testStream
import org.jellyfin.playback.jellyfin.videoEntry
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlaybackErrorCode
import org.jellyfin.sdk.model.extensions.inWholeTicks
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TestTimeSource

class PlaybackEventServiceTests : FunSpec({
	lateinit var job: Job

	beforeTest { job = Job() }
	afterTest { job.cancel() }

	class Setup {
		val player = TestPlayer(job)
		val restarts = player.start(StreamRestartService(Dispatchers.Unconfined))
		val service = player.start(PlaybackEventService(restarts, PlaybackErrorPolicy(TestTimeSource()), Dispatchers.Unconfined))
		val events = mutableListOf<PlaybackEvent>()

		suspend fun started() = apply {
			player.awaitEventCollector()
			player.awaitStreamCollector()
			CoroutineScope(Dispatchers.Unconfined + job).launch(start = CoroutineStart.UNDISPATCHED) {
				service.events.collect(events::add)
			}
		}
	}

	test("an error is retried at its position without direct play, then without direct stream, then playback is over") {
		val setup = Setup().started()
		val entry = videoEntry()
		var stream = testStream(entry)
		setup.player.play(stream)

		setup.player.error(stream, position = 7.minutes)
		setup.events shouldBe listOf(PlaybackEvent.Retrying(entry, liveDirectFailed = false))
		entry.streamOptions shouldBe StreamOptions(startTicks = 7.minutes.inWholeTicks, enableDirectPlay = false)
		setup.player.refreshes.single().seekTo() shouldBe 7.minutes
		setup.player.refreshes.single().done.complete(true)

		stream = testStream(entry, MediaConversionMethod.Remux, identifier = "second")
		setup.player.play(stream)
		setup.player.error(stream)
		entry.streamOptions?.enableDirectStream shouldBe false
		entry.streamOptions?.allowStreamCopy shouldBe false
		setup.player.refreshes.last().done.complete(true)

		stream = testStream(entry, MediaConversionMethod.Remux, identifier = "third")
		setup.player.play(stream)
		setup.player.error(stream)
		setup.events.last() shouldBe PlaybackEvent.TooManyErrors(entry)
		setup.player.refreshes shouldHaveSize 2
	}

	test("errors of the old stream while the new one is requested do not count") {
		val setup = Setup().started()
		val stream = testStream(videoEntry())
		setup.player.play(stream)

		repeat(3) { setup.player.error(stream) }

		setup.events shouldHaveSize 1
		setup.player.refreshes shouldHaveSize 1
	}

	test("a late error of an entry or stream that is gone is ignored") {
		val setup = Setup().started()
		val first = testStream(videoEntry())
		setup.player.play(first)
		setup.player.play(testStream(videoEntry()))
		setup.player.error(first)

		setup.player.entry.value = null
		setup.player.error(first)

		setup.events.shouldBeEmpty()
		setup.player.refreshes.shouldBeEmpty()
	}

	test("a live channel played directly is transcoded, without a position") {
		val setup = Setup().started()
		val channel = videoEntry(BaseItemKind.TV_CHANNEL)
		val stream = testStream(channel)
		setup.player.play(stream)

		setup.player.error(stream)

		setup.events shouldBe listOf(PlaybackEvent.Retrying(channel, liveDirectFailed = true))
		channel.streamOptions shouldBe StreamOptions(liveDirect = false, enableDirectPlay = false, enableDirectStream = false)
		setup.player.refreshes.single().seekTo() shouldBe null
	}

	test("a song that fails is skipped, but not the whole queue") {
		val setup = Setup().started()
		fun fail() = testStream(videoEntry(BaseItemKind.AUDIO, options = null, mediaType = MediaType.AUDIO)).also {
			setup.player.play(it)
			setup.player.error(it)
		}

		repeat(4) { fail() }
		setup.player.skips shouldBe 2

		val playing = fail()
		setup.player.events.tryEmit(PlayerBackendEvent.PlayStateChanged(PlayState.PLAYING, playing, 1.minutes))
		fail()
		setup.player.skips shouldBe 3
	}

	test("the music path has no messages and no retries") {
		val setup = Setup().started()
		val song = videoEntry(BaseItemKind.AUDIO, options = null, mediaType = MediaType.AUDIO)
		val stream = testStream(song, MediaConversionMethod.Transcode)
		setup.player.play(stream)
		setup.player.error(stream)

		setup.service.handlesFailure(song) shouldBe false
		setup.service.handlesFailure(videoEntry(BaseItemKind.EPISODE, options = null)) shouldBe false
		setup.events.shouldBeEmpty()
		setup.player.refreshes.shouldBeEmpty()
	}

	test("a stream the server refuses is reported with its reason") {
		val setup = Setup().started()
		val entry = videoEntry()

		setup.service.handlesFailure(entry) shouldBe true
		setup.service.onStreamFailure(entry, PlaybackInfoException(UUID.randomUUID(), PlaybackErrorCode.NOT_ALLOWED))
		setup.service.onStreamFailure(entry, null)

		setup.events shouldBe listOf(
			PlaybackEvent.StreamFailed(entry, StreamFailure.NOT_ALLOWED),
			PlaybackEvent.StreamFailed(entry, StreamFailure.UNKNOWN),
		)
	}

	test("a missing episode asks, depending on whether the queue goes on") {
		val setup = Setup().started()
		val entry = videoEntry(BaseItemKind.EPISODE)
		val error = MissingItemException(UUID.randomUUID())
		setup.player.entry.value = entry

		setup.service.onStreamFailure(entry, error)
		setup.player.next = videoEntry(BaseItemKind.EPISODE)
		setup.service.onStreamFailure(entry, error)
		// Left meanwhile
		setup.player.entry.value = setup.player.next
		setup.service.onStreamFailure(entry, error)

		setup.events shouldBe listOf(
			PlaybackEvent.ItemMissing(entry, hasNext = false),
			PlaybackEvent.ItemMissing(entry, hasNext = true),
		)
	}

	test("the transcode notice comes once per item, never for live TV or direct play") {
		val setup = Setup().started()
		val movie = videoEntry()
		val always = videoEntry(options = StreamOptions(transcodePolicy = TranscodePolicy.ALWAYS))

		setup.player.play(testStream(movie, MediaConversionMethod.Transcode, transcodeReasons = listOf("AudioCodecNotSupported")))
		setup.player.play(testStream(movie, MediaConversionMethod.Transcode, identifier = "other track"))
		setup.player.play(testStream(videoEntry(BaseItemKind.TV_CHANNEL), MediaConversionMethod.Transcode))
		setup.player.play(testStream(videoEntry()))
		setup.player.play(testStream(videoEntry(), MediaConversionMethod.Remux))
		setup.player.play(testStream(always, MediaConversionMethod.Transcode))

		setup.events shouldBe listOf(
			PlaybackEvent.TranscodeNotice(movie, listOf("AudioCodecNotSupported"), bySetting = false),
			PlaybackEvent.TranscodeNotice(always, emptyList(), bySetting = true),
		)
	}
})
