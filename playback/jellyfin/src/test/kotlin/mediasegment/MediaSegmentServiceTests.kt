package org.jellyfin.playback.jellyfin.mediasegment

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.TestPlayer
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.testStream
import org.jellyfin.playback.jellyfin.videoEntry
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.Response
import org.jellyfin.sdk.api.operations.MediaSegmentsApi
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaSegmentDtoQueryResult
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.extensions.inWholeTicks
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

class MediaSegmentServiceTests : FunSpec({
	lateinit var job: Job

	beforeTest { job = Job() }
	afterTest { job.cancel() }

	class Setup {
		val player = TestPlayer(job)
		val answers = mutableMapOf<UUID, CompletableDeferred<Response<MediaSegmentDtoQueryResult>>>()
		private val segments = mockk<MediaSegmentsApi> {
			coEvery { getItemSegments(any(), any()) } coAnswers { answers.getOrPut(firstArg()) { CompletableDeferred() }.await() }
		}
		private val api = mockk<ApiClient> { every { getOrCreateApi(MediaSegmentsApi::class, any()) } returns segments }
		val service = player.start(
			MediaSegmentService(api, { mapOf(MediaSegmentType.RECAP to MediaSegmentAction.SKIP) }, Dispatchers.Unconfined),
		)

		fun answer(entry: QueueEntry) {
			val item = requireNotNull(entry.baseItem).id
			val recap = MediaSegmentDto(
				id = UUID.randomUUID(), itemId = item, type = MediaSegmentType.RECAP, startTicks = 0, endTicks = 1.minutes.inWholeTicks,
			)
			answers.getOrPut(item) { CompletableDeferred() }
				.complete(Response(MediaSegmentDtoQueryResult(listOf(recap), 1, 0), 200, emptyMap()))
		}

		fun play(entry: QueueEntry, at: Duration) {
			player.position = player.position.copy(active = at)
			player.play(testStream(entry))
		}
	}

	test("a recap at the start is skipped although it is known only after the start") {
		val setup = Setup()
		val entry = videoEntry()
		setup.play(entry, 300.milliseconds)
		setup.answer(entry)

		verify(exactly = 1) { setup.player.state.skipTo(1.minutes) }
	}

	test("who goes on inside the recap keeps it") {
		val setup = Setup()
		val entry = videoEntry()
		setup.play(entry, 30_000.milliseconds)
		setup.answer(entry)

		verify(exactly = 0) { setup.player.state.skipTo(any()) }
	}

	test("the next item does not wait for the segments of the one before") {
		val setup = Setup()
		setup.play(videoEntry(), 300.milliseconds)
		val entry = videoEntry()
		setup.play(entry, 300.milliseconds)
		setup.answer(entry)

		verify(exactly = 1) { setup.player.state.skipTo(1.minutes) }
	}

	test("a part can be skipped all the time it runs, not outside of it nor in another item") {
		val setup = Setup()
		val entry = videoEntry()
		setup.play(entry, 300.milliseconds)
		setup.answer(entry)

		setup.service.skippableAt(30_000.milliseconds)?.type shouldBe MediaSegmentType.RECAP
		setup.service.skippableAt(1.minutes) shouldBe null
		setup.play(videoEntry(), 300.milliseconds)
		setup.service.skippableAt(30_000.milliseconds) shouldBe null
	}
})
