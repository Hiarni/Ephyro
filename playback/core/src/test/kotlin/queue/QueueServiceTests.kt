package org.jellyfin.playback.core.queue

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.PlayerState
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamContainer
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.model.PlaybackOrder
import org.jellyfin.playback.core.model.RepeatMode
import org.jellyfin.playback.core.queue.supplier.QueueSupplier
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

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
	return QueueService(Dispatchers.Unconfined).apply { initialize(mockk<PlaybackManager>(), state, job + Dispatchers.Unconfined) }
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

	test("entries added while one plays are told") {
		val queue = createQueue(job)
		queue.addSupplier(ListQueueSupplier(entries.take(1)))
		val additions = queue.additions.value
		val fetched = queue.entries.value
		queue.addSupplier(ListQueueSupplier(entries.drop(1)))

		queue.entries.value shouldBe fetched
		queue.additions.value shouldBe additions + 1
		queue.estimatedSize shouldBe 5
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

	/** A queue that sees the events of a backend, with what follows an entry decided by [interceptor]. */
	class EndingPlayer(
		repeat: RepeatMode = RepeatMode.NONE,
		order: PlaybackOrder = PlaybackOrder.DEFAULT,
		interceptor: EntryEndInterceptor? = null,
	) {
		val events = MutableSharedFlow<PlayerBackendEvent>(extraBufferCapacity = 16)
		val repeatMode = MutableStateFlow(repeat)
		val state = mockk<PlayerState>(relaxed = true) {
			every { playbackOrder } returns MutableStateFlow(order)
			every { repeatMode } returns this@EndingPlayer.repeatMode
			every { backendEvents } returns events
		}
		val queue = QueueService(Dispatchers.Unconfined, interceptor)

		suspend fun start(index: Int) {
			// Without the dispatcher another thread subscribes, and an event sent meanwhile is lost or handled too late
			queue.initialize(mockk<PlaybackManager>(), state, job + Dispatchers.Unconfined)
			events.subscriptionCount.value shouldBe 1
			queue.addSupplier(ListQueueSupplier(entries), index)
		}

		fun end(entry: QueueEntry) {
			val stream = PlayableMediaStream("session", MediaConversionMethod.None, MediaStreamContainer("mkv"), emptyList(), entry, "")
			events.tryEmit(PlayerBackendEvent.MediaStreamEnded(stream, 20.minutes)) shouldBe true
		}
	}

	test("without an interceptor the queue moves on and stops after the last entry") {
		val player = EndingPlayer()
		player.start(3)

		player.end(entries[3])
		player.queue.entry.value shouldBeSameInstanceAs entries[4]
		player.end(entries[4])
		player.queue.entry.value.shouldBeNull()
		player.queue.entryIndex.value shouldBe Queue.INDEX_NONE
	}

	test("repeat plays the same entry again") {
		val player = EndingPlayer(RepeatMode.REPEAT_ENTRY_INFINITE)
		player.start(1)

		player.end(entries[1])
		player.queue.entry.value shouldBeSameInstanceAs entries[1]
		verify(exactly = 1) { player.state.seek(Duration.ZERO) }
		verify(exactly = 1) { player.state.play() }
	}

	test("after repeats previous goes to the entry before at once") {
		val player = EndingPlayer(RepeatMode.REPEAT_ENTRY_INFINITE)
		player.start(1)
		repeat(3) { player.end(entries[1]) }

		player.queue.previous() shouldBeSameInstanceAs entries[0]
	}

	test("what is added after the end plays, not the old entries again") {
		val player = EndingPlayer()
		player.start(4)
		player.end(entries[4])

		val added = List(2) { QueueEntry() }
		player.queue.addSupplier(ListQueueSupplier(added))
		player.queue.entry.value shouldBeSameInstanceAs added[0]
		player.queue.entryIndex.value shouldBe 5
	}

	test("removing the last entry while it plays ends playback") {
		val player = EndingPlayer()
		player.start(4)
		player.queue.removeEntry(entries[4])

		player.queue.entry.value.shouldBeNull()
		player.queue.entryIndex.value shouldBe Queue.INDEX_NONE
	}

	test("removing the playing entry goes on with the next and leaves no trace in the history") {
		val player = EndingPlayer()
		player.start(0)
		player.queue.next()
		player.queue.next()
		player.queue.removeEntry(entries[2])

		player.queue.entry.value shouldBeSameInstanceAs entries[3]
		player.queue.previous() shouldBeSameInstanceAs entries[1]
		player.queue.previous() shouldBeSameInstanceAs entries[0]
	}

	test("in shuffle every other entry still comes once after the playing one was removed") {
		repeat(20) {
			val player = EndingPlayer(order = PlaybackOrder.SHUFFLE)
			player.start(3)
			player.queue.removeEntry(entries[3])

			val played = generateSequence(player.queue.entry.value) { runBlocking { player.queue.next() } }.toList()
			played shouldContainExactlyInAnyOrder entries - entries[3]
		}
	}

	test("an end that arrives after a manual next does not move on again") {
		val player = EndingPlayer()
		player.start(1)

		player.queue.next()
		player.end(entries[1])

		player.queue.entry.value shouldBeSameInstanceAs entries[2]
	}

	test("the same end twice moves on once") {
		val player = EndingPlayer()
		player.start(1)

		player.end(entries[1])
		player.end(entries[1])

		player.queue.entry.value shouldBeSameInstanceAs entries[2]
	}

	test("an end that arrives after a stop starts nothing") {
		val player = EndingPlayer()
		player.start(1)

		player.queue.clear()
		player.end(entries[1])

		player.queue.entry.value.shouldBeNull()
		player.queue.entryIndex.value shouldBe Queue.INDEX_NONE
	}

	test("an interceptor that holds keeps the queue where it is") {
		val asked = mutableListOf<QueueEntry>()
		val player = EndingPlayer { entry ->
			asked += entry
			EntryEndAction.HOLD
		}
		player.start(1)

		player.end(entries[1])

		asked shouldBe listOf(entries[1])
		player.queue.entry.value shouldBeSameInstanceAs entries[1]
	}

	test("an interceptor can move on in queue order whatever the repeat mode says") {
		val player = EndingPlayer(RepeatMode.REPEAT_ENTRY_INFINITE) { EntryEndAction.NEXT_IN_QUEUE }
		player.start(1)

		player.end(entries[1])

		player.queue.entry.value shouldBeSameInstanceAs entries[2]
		player.repeatMode.value shouldBe RepeatMode.REPEAT_ENTRY_INFINITE
	}

	test("the user's next while the interceptor decides wins") {
		val decision = CompletableDeferred<EntryEndAction>()
		val player = EndingPlayer { decision.await() }
		player.start(1)

		player.end(entries[1])
		player.queue.next()
		decision.complete(EntryEndAction.ADVANCE)

		player.queue.entry.value shouldBeSameInstanceAs entries[2]
	}

	test("a stop while the interceptor decides wins") {
		val decision = CompletableDeferred<EntryEndAction>()
		val player = EndingPlayer { decision.await() }
		player.start(1)

		player.end(entries[1])
		player.queue.clear()
		decision.complete(EntryEndAction.NEXT_IN_QUEUE)

		player.queue.entry.value.shouldBeNull()
	}

	test("the playing entry can be put into a larger queue without playing it again") {
		val queue = createQueue(job)
		val playing = QueueEntry()
		queue.addSupplier(ListQueueSupplier(listOf(playing)))

		queue.surroundEntry(playing, ListQueueSupplier(entries), 2) shouldBe true

		queue.entry.value shouldBeSameInstanceAs playing
		queue.entryIndex.value shouldBe 2
		queue.estimatedSize shouldBe 5
		queue.peekPrevious() shouldBeSameInstanceAs entries[1]
		queue.next() shouldBeSameInstanceAs entries[3]
		queue.previous() shouldBeSameInstanceAs playing
	}

	test("surrounding fails for an entry that no longer plays or an index outside the queue") {
		val queue = createQueue(job)
		queue.addSupplier(ListQueueSupplier(entries), 1)

		queue.surroundEntry(entries[0], ListQueueSupplier(List(3) { QueueEntry() }), 1) shouldBe false
		queue.surroundEntry(entries[1], ListQueueSupplier(List(3) { QueueEntry() }), 3) shouldBe false

		queue.entry.value shouldBeSameInstanceAs entries[1]
		queue.estimatedSize shouldBe 5
	}
})
