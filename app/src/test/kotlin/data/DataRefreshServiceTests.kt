package org.jellyfin.androidtv.data

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.data.model.DataRefreshService
import java.time.Instant
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class DataRefreshServiceTests : FunSpec({
	fun at(second: Long) = Instant.ofEpochSecond(second)

	test("only the titles changed since are named, each with its last change") {
		val service = DataRefreshService()
		val (first, second) = List(2) { UUID.randomUUID() }
		service.userDataChanged(listOf(first, second), at(1))
		service.userDataChanged(listOf(first), at(5))
		service.changedSince(at(0)) shouldContainExactlyInAnyOrder listOf(first, second)
		service.changedSince(at(1)) shouldContainExactlyInAnyOrder listOf(first)
		service.changedSince(at(5)).shouldBeEmpty()
		service.mayHaveChanged(setOf(second), at(1)) shouldBe false
		service.lastUserDataUpdate shouldBe at(5)
	}

	test("two changes at the same moment are told one by one") {
		val service = DataRefreshService()
		service.userDataChanged(listOf(UUID.randomUUID()), at(1))
		val first = service.userDataUpdates.value
		service.userDataChanged(listOf(UUID.randomUUID()), at(1))
		(service.userDataUpdates.value == first) shouldBe false
	}

	test("after a time nobody listened any title may have changed") {
		val service = DataRefreshService()
		service.userDataUnheard(at(3))
		service.mayHaveChanged(setOf(UUID.randomUUID()), at(2)) shouldBe true
		service.mayHaveChanged(setOf(UUID.randomUUID()), at(3)) shouldBe false
	}

	test("the pages wait for the report of a playback, but not for one that is lost") {
		runTest {
			val service = DataRefreshService()
			service.awaitPlaybackReported()
			currentTime shouldBe 0

			service.playbackEnded()
			var done = false
			launch {
				service.awaitPlaybackReported()
				done = true
			}
			advanceTimeBy(200)
			done shouldBe false
			service.playbackReported()
			runCurrent()
			done shouldBe true

			service.playbackEnded()
			service.awaitPlaybackReported(500)
			// Another page still waits as long as it needs
			service.awaitPlaybackReported()
			val waited = currentTime
			service.awaitPlaybackReported()
			currentTime shouldBe waited
		}
	}
})
