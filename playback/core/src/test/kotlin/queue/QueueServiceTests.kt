package org.jellyfin.playback.core.queue

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.PlayerState
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.model.PlaybackOrder
import org.jellyfin.playback.core.model.RepeatMode
import org.jellyfin.playback.core.queue.supplier.QueueSupplier

private class ListQueueSupplier(val entries: List<QueueEntry>) : QueueSupplier {
	override val size: Int get() = entries.size
	override suspend fun getItem(index: Int): QueueEntry? = entries.getOrNull(index)
}

private fun createQueue(job: Job): QueueService {
	val state = mockk<PlayerState> {
		every { playbackOrder } returns MutableStateFlow(PlaybackOrder.DEFAULT)
		every { repeatMode } returns MutableStateFlow(RepeatMode.NONE)
		every { backendEvents } returns MutableSharedFlow<PlayerBackendEvent>()
	}
	// Unconfined runs the queue's main thread work right away, so each call is done when it returns
	return QueueService(Dispatchers.Unconfined).apply { initialize(mockk<PlaybackManager>(), state, job) }
}

class QueueServiceTests : FunSpec({
	val entries = List(5) { QueueEntry() }
	lateinit var job: Job

	beforeTest { job = Job() }
	afterTest { job.cancel() }

	test("starts at the chosen index") {
		val queue = createQueue(job)
		queue.addSupplier(ListQueueSupplier(entries), 2)

		queue.entryIndex.value shouldBe 2
		queue.entry.value shouldBeSameInstanceAs entries[2]
	}

	test("next after a start in the middle plays the following entry") {
		val queue = createQueue(job)
		queue.addSupplier(ListQueueSupplier(entries), 2)

		queue.next() shouldBeSameInstanceAs entries[3]
		queue.entryIndex.value shouldBe 3
	}

	test("previous without history goes to the entry before the start") {
		val queue = createQueue(job)
		queue.addSupplier(ListQueueSupplier(entries), 2)

		queue.peekPrevious() shouldBeSameInstanceAs entries[1]
		queue.previous() shouldBeSameInstanceAs entries[1]
		queue.entryIndex.value shouldBe 1
	}

	test("previous after next returns to the played entry") {
		val queue = createQueue(job)
		queue.addSupplier(ListQueueSupplier(entries), 2)
		queue.next()

		queue.previous() shouldBeSameInstanceAs entries[2]
		queue.previous() shouldBeSameInstanceAs entries[1]
		queue.previous() shouldBeSameInstanceAs entries[0]
		queue.previous().shouldBeNull()
		queue.entryIndex.value shouldBe 0
	}

	test("a start index outside the queue starts at the first entry") {
		for (startIndex in listOf(5, 42, -1)) {
			val queue = createQueue(job)
			queue.addSupplier(ListQueueSupplier(entries), startIndex)

			queue.entryIndex.value shouldBe 0
			queue.entry.value shouldBeSameInstanceAs entries[0]
		}
	}

	test("without a start index the queue starts at the first entry") {
		val queue = createQueue(job)
		queue.addSupplier(ListQueueSupplier(entries))

		queue.entryIndex.value shouldBe 0
	}

	test("a start index only applies when nothing plays yet") {
		val queue = createQueue(job)
		queue.addSupplier(ListQueueSupplier(entries), 1)
		queue.addSupplier(ListQueueSupplier(List(3) { QueueEntry() }), 2)

		queue.entryIndex.value shouldBe 1
	}

	test("after clearing a queue with removed entries the next start index still fits") {
		val queue = createQueue(job)
		queue.addSupplier(ListQueueSupplier(List(3) { QueueEntry() }))
		queue.removeEntry(queue.entry.value!!)
		queue.clear()

		queue.addSupplier(ListQueueSupplier(entries), 4)

		queue.entryIndex.value shouldBe 4
	}
})
