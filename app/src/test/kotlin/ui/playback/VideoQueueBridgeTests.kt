package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamContainer
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.mediastream.mediaStream
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

private fun episodes(count: Int) = List(count) { BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE) }

private fun streamOf(entry: QueueEntry) = PlayableMediaStream(
	identifier = "stream",
	conversionMethod = MediaConversionMethod.None,
	container = MediaStreamContainer("mkv"),
	tracks = emptyList(),
	queueEntry = entry,
	url = "https://example.invalid/stream",
)

class VideoQueueBridgeTests : FunSpec({
	test("the new player starts at the position set by the launcher") {
		val manager = VideoQueueManager()
		val items = episodes(5)
		manager.setCurrentVideoQueue(items)
		manager.setCurrentMediaPosition(2)

		val start = manager.toVideoQueueStart()

		start.items shouldBeSameInstanceAs manager.getCurrentVideoQueue()
		start.startIndex shouldBe 2
	}

	test("a position outside the items starts at the first item") {
		val items = episodes(3)

		videoQueueStart(items, 3).startIndex shouldBe 0
		videoQueueStart(items, -1).startIndex shouldBe 0
		videoQueueStart(emptyList(), 0).startIndex shouldBe 0
	}

	test("entry changes are written back as the legacy position") {
		val manager = VideoQueueManager()
		manager.setCurrentVideoQueue(episodes(5))
		manager.setCurrentMediaPosition(1)
		val items = manager.getCurrentVideoQueue()

		manager.syncCurrentMediaPosition(items, 2) shouldBe true
		manager.getCurrentMediaPosition() shouldBe 2
		manager.syncCurrentMediaPosition(items, 4) shouldBe true
		manager.getCurrentMediaPosition() shouldBe 4
	}

	test("no entry (queue cleared or ended) keeps the last position") {
		val manager = VideoQueueManager()
		manager.setCurrentVideoQueue(episodes(5))
		manager.setCurrentMediaPosition(3)

		manager.syncCurrentMediaPosition(manager.getCurrentVideoQueue(), -1) shouldBe false
		manager.syncCurrentMediaPosition(manager.getCurrentVideoQueue(), 5) shouldBe false
		manager.getCurrentMediaPosition() shouldBe 3
	}

	test("a queue launched later is not overwritten by the old player queue") {
		val manager = VideoQueueManager()
		manager.setCurrentVideoQueue(episodes(5))
		val oldItems = manager.getCurrentVideoQueue()
		manager.setCurrentVideoQueue(episodes(5))
		manager.setCurrentMediaPosition(1)

		manager.syncCurrentMediaPosition(oldItems, 3) shouldBe false
		manager.getCurrentMediaPosition() shouldBe 1
	}

	test("the resume seek waits until the start entry is current") {
		val previous = QueueEntry().apply { mediaStream = streamOf(this) }
		val start = QueueEntry().apply { mediaStream = streamOf(this) }
		val entries = flowOf(null, previous, start)

		val seen = mutableListOf<QueueEntry>()
		awaitStartStream(entries) { entry -> seen.add(entry); entry === start } shouldBeSameInstanceAs start.mediaStream
		seen.size shouldBe 2
	}

	test("the resume seek waits for the stream of the start entry") {
		val start = QueueEntry()
		val entries = MutableStateFlow<QueueEntry?>(null)
		val waiter = CoroutineScope(Dispatchers.Unconfined).async { awaitStartStream(entries) { it === start } }

		entries.value = start
		waiter.isCompleted shouldBe false

		val stream = streamOf(start)
		start.mediaStream = stream
		waiter.isCompleted shouldBe true
		waiter.await() shouldBeSameInstanceAs stream
	}

	test("the start position is for the start entry only, not for the one the user went on to") {
		val start = QueueEntry()
		val next = QueueEntry()
		val entries = MutableStateFlow<QueueEntry?>(start)
		var seeks = 0
		fun begin() = CoroutineScope(Dispatchers.Unconfined).launch { atStartStream(entries, { it === start }) { seeks++ } }

		val skipped = begin()
		entries.value = next
		start.mediaStream = streamOf(start)
		skipped.isCompleted shouldBe true
		seeks shouldBe 0

		entries.value = start
		begin().isCompleted shouldBe true
		seeks shouldBe 1
	}
})
