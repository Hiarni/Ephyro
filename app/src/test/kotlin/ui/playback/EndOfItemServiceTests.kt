package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.coVerify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.preference.constant.NextUpBehavior
import org.jellyfin.androidtv.ui.playback.rewrite.EndOfItemAction
import org.jellyfin.androidtv.ui.playback.rewrite.EndOfItemEvent
import org.jellyfin.androidtv.ui.playback.rewrite.EndOfItemService
import org.jellyfin.androidtv.ui.playback.rewrite.endOfItemAction
import org.jellyfin.playback.core.PlayerState
import org.jellyfin.playback.core.mediastream.isLiveChannel
import org.jellyfin.playback.core.queue.EntryEndAction
import org.jellyfin.playback.core.queue.Queue
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import java.util.UUID

class EndOfItemActionTests : FunSpec({
	fun decide(
		type: BaseItemKind = BaseItemKind.EPISODE,
		hasNext: Boolean = true,
		sleepTimerEndsHere: Boolean = false,
		stillWatchingDue: Boolean = false,
		nextUpBehavior: NextUpBehavior = NextUpBehavior.EXTENDED,
	) = endOfItemAction(type, hasNext, { sleepTimerEndsHere }, stillWatchingDue, nextUpBehavior)

	test("nothing after the item stops, and uses the sleep timer up") {
		var asked = false
		endOfItemAction(
			type = BaseItemKind.EPISODE,
			hasNext = false,
			sleepTimerEndsHere = { true.also { asked = true } },
			stillWatchingDue = true,
			nextUpBehavior = NextUpBehavior.EXTENDED,
		) shouldBe EndOfItemAction.STOP
		asked shouldBe true
	}

	test("the sleep timer at the end of the item stops, also after a trailer") {
		decide(sleepTimerEndsHere = true, stillWatchingDue = true) shouldBe EndOfItemAction.STOP
		decide(type = BaseItemKind.TRAILER, sleepTimerEndsHere = true) shouldBe EndOfItemAction.STOP
	}

	test("a trailer moves on silently") {
		decide(type = BaseItemKind.TRAILER) shouldBe EndOfItemAction.ADVANCE
		decide(type = BaseItemKind.TRAILER, stillWatchingDue = true) shouldBe EndOfItemAction.ADVANCE
	}

	test("next up shows in both of its styles") {
		decide(nextUpBehavior = NextUpBehavior.EXTENDED) shouldBe EndOfItemAction.NEXT_UP
		decide(nextUpBehavior = NextUpBehavior.MINIMAL) shouldBe EndOfItemAction.NEXT_UP
		decide(type = BaseItemKind.MOVIE) shouldBe EndOfItemAction.NEXT_UP
	}

	test("still watching goes before next up and works without it") {
		decide(stillWatchingDue = true) shouldBe EndOfItemAction.STILL_WATCHING
		decide(stillWatchingDue = true, nextUpBehavior = NextUpBehavior.DISABLED) shouldBe EndOfItemAction.STILL_WATCHING
	}

	test("without both screens the next item plays") {
		decide(nextUpBehavior = NextUpBehavior.DISABLED) shouldBe EndOfItemAction.ADVANCE
	}
})

class EndOfItemServiceTests : FunSpec({
	fun entry(
		type: BaseItemKind = BaseItemKind.EPISODE,
		mediaType: MediaType = MediaType.VIDEO,
		fromMusicPath: Boolean = false,
	) = QueueEntry().also {
		it.baseItem = BaseItemDto(id = UUID.randomUUID(), type = type, mediaType = mediaType)
		if (!fromMusicPath) it.streamOptions = StreamOptions()
	}

	class Setup(val current: QueueEntry, val next: QueueEntry?, var nextUpBehavior: NextUpBehavior = NextUpBehavior.EXTENDED) {
		var stillWatchingDue = false
		var stillWatchingDueAfter = false
		var part: UUID? = null
		val entries = MutableStateFlow<QueueEntry?>(current)
		val queue = mockk<Queue> {
			every { entry } returns this@Setup.entries
			every { entryIndex } returns MutableStateFlow(2)
			coEvery { peekNext(any<Boolean>(), any<Boolean>()) } answers { next }
		}
		val player = mockk<PlayerState>(relaxed = true) { every { stop() } answers { entries.value = null } }
		val service = EndOfItemService(
			nextUpBehavior = { nextUpBehavior },
			stillWatchingDue = { stillWatchingDue },
			stillWatchingDueAfter = { _, _ -> stillWatchingDueAfter },
			isPart = { it != null && it == part },
		)
		val events = mutableListOf<EndOfItemEvent>()

		suspend fun end() = service.onEntryEnd(current, queue, player)
	}

	/** Run [block] with the events of the service collected. */
	fun Setup.collecting(block: suspend Setup.() -> Unit) = runTest {
		backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { service.events.collect(events::add) }
		block()
	}

	afterTest { SleepTimer.clear() }

	test("only when playback goes on by itself the next item is loaded ahead") {
		runTest {
			val setup = Setup(entry(), entry())
			setup.service.stopsAfter(setup.current, setup.queue) shouldBe true

			setup.nextUpBehavior = NextUpBehavior.DISABLED
			setup.service.stopsAfter(setup.current, setup.queue) shouldBe false
			setup.stillWatchingDueAfter = true
			setup.service.stopsAfter(setup.current, setup.queue) shouldBe true
			setup.service.stopsAfter(entry(BaseItemKind.TRAILER), setup.queue) shouldBe false

			// The second file of the title is not asked about
			setup.part = setup.next?.baseItem?.id
			setup.service.stopsAfter(setup.current, setup.queue) shouldBe false
		}
	}

	test("the second file of an episode follows without a question, and the sleep timer waits for it") {
		val first = entry()
		val second = entry()
		Setup(first, second).collecting {
			stillWatchingDue = true
			SleepTimer.stopAtEndOf(first.baseItem!!.id)
			part = second.baseItem!!.id
			end() shouldBe EntryEndAction.NEXT_IN_QUEUE
			verify(exactly = 0) { player.stop() }
			events shouldBe emptyList()
			SleepTimer.endOfItemId shouldBe second.baseItem!!.id
		}
	}

	test("the sleep timer goes along when the user skips to the second file, not to another title") {
		val setup = Setup(entry(), entry())
		val (first, second, other) = List(3) { UUID.randomUUID() }
		setup.part = second
		SleepTimer.stopAtEndOf(first)

		setup.service.onEntry(0, first)
		setup.service.onEntry(1, second)
		SleepTimer.endOfItemId shouldBe second
		setup.service.onEntry(2, other)
		SleepTimer.endOfItemId shouldBe second

		// From another place in the queue it is another title
		SleepTimer.stopAtEndOf(other)
		setup.service.onEntry(1, second)
		SleepTimer.endOfItemId shouldBe other
	}

	test("next up stops the player and names the next item with its place in the queue") {
		val next = entry()
		Setup(entry(), next).collecting {
			end() shouldBe EntryEndAction.HOLD

			verify(exactly = 1) { player.stop() }
			events shouldBe listOf(EndOfItemEvent.NextUp(next.baseItem!!.id, 3))
		}
	}

	test("still watching stops the player") {
		val next = entry()
		Setup(entry(), next).collecting {
			stillWatchingDue = true
			end() shouldBe EntryEndAction.HOLD

			verify(exactly = 1) { player.stop() }
			events shouldBe listOf(EndOfItemEvent.StillWatching(next.baseItem!!.id, 3))
		}
	}

	test("the last item closes the player") {
		Setup(entry(), null).collecting {
			end() shouldBe EntryEndAction.HOLD

			verify(exactly = 1) { player.stop() }
			events shouldBe listOf(EndOfItemEvent.Finished)
		}
	}

	test("the sleep timer closes the player at the end of its item and is used up") {
		Setup(entry(), entry()).collecting {
			SleepTimer.stopAtEndOf(current.baseItem!!.id)
			end() shouldBe EntryEndAction.HOLD

			events shouldBe listOf(EndOfItemEvent.Close)
			SleepTimer.isActive shouldBe false
		}
	}

	test("after the last item the sleep timer closes too, nothing is suggested to someone asleep") {
		Setup(entry(BaseItemKind.MOVIE), null).collecting {
			SleepTimer.stopAtEndOf(current.baseItem!!.id)
			end() shouldBe EntryEndAction.HOLD

			events shouldBe listOf(EndOfItemEvent.Close)
		}
	}

	test("a trailer lets the queue go on without stopping") {
		Setup(entry(BaseItemKind.TRAILER), entry(BaseItemKind.MOVIE)).collecting {
			end() shouldBe EntryEndAction.NEXT_IN_QUEUE

			verify(exactly = 0) { player.stop() }
			events.shouldBeEmpty()
		}
	}

	test("music and videos from a mixed music list go on as before and keep the sleep timer") {
		val track = entry(BaseItemKind.AUDIO, MediaType.AUDIO, fromMusicPath = true)
		val clip = entry(BaseItemKind.MUSIC_VIDEO, fromMusicPath = true)
		for (current in listOf(track, clip)) Setup(current, entry()).collecting {
			stillWatchingDue = true
			SleepTimer.stopAtEndOf(current.baseItem!!.id)

			end() shouldBe EntryEndAction.ADVANCE

			coVerify(exactly = 0) { queue.peekNext(any<Boolean>(), any<Boolean>()) }
			verify(exactly = 0) { player.stop() }
			events.shouldBeEmpty()
			SleepTimer.isActive shouldBe true
		}
	}

	test("a live channel that ends closes the player instead of offering the next channel") {
		val television = entry(BaseItemKind.TV_CHANNEL)
		val radio = entry(BaseItemKind.TV_CHANNEL, MediaType.AUDIO)
		for (channel in listOf(television, radio)) {
			channel.isLiveChannel = true
			Setup(channel, entry(BaseItemKind.TV_CHANNEL)).collecting {
				end() shouldBe EntryEndAction.HOLD
				events shouldBe listOf(EndOfItemEvent.Close)
			}
		}
	}

	test("a user who moves on or stops while the next item is looked up wins, the timer is not used up") {
		for (after in listOf(entry(), null)) {
			val setup = Setup(entry(), entry())
			val lookup = CompletableDeferred<QueueEntry?>()
			coEvery { setup.queue.peekNext(any<Boolean>(), any<Boolean>()) } coAnswers { lookup.await() }
			SleepTimer.stopAtEndOf(setup.current.baseItem!!.id)

			val result = CoroutineScope(Dispatchers.Unconfined).async { setup.end() }
			setup.entries.value = after
			lookup.complete(entry())

			result.await() shouldBe EntryEndAction.HOLD
			verify(exactly = 0) { setup.player.stop() }
			SleepTimer.isActive shouldBe true
		}
	}
})
