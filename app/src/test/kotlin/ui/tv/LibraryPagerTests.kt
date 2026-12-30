package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.tv.card.CardListStyle
import org.jellyfin.androidtv.ui.tv.card.CardModel
import org.jellyfin.androidtv.ui.tv.library.LibraryEntry
import org.jellyfin.androidtv.ui.tv.library.LibraryEntryFactory
import org.jellyfin.androidtv.ui.tv.library.LibraryPager
import org.jellyfin.androidtv.ui.tv.library.LibrarySource
import org.jellyfin.androidtv.ui.tv.library.LibrarySourcePage
import org.jellyfin.androidtv.ui.tv.library.mergeLibraryFirstPage
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import java.util.UUID
import kotlin.coroutines.EmptyCoroutineContext

private fun pagerItems(count: Int) = List(count) { BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE) }

/** Cards whose title tells which factory built them. */
private fun pagerFactory(version: String) = LibraryEntryFactory { item, key ->
	LibraryEntry(
		item = item,
		row = BaseItemDtoBaseRowItem(item, staticHeight = true),
		model = CardModel(key, item.id, version, null, null, null, 0f, 0f, 0),
	)
}

/** Serves [items] page by page; the pages listed in [failing] fail once. */
private class PagerSource(val items: List<BaseItemDto>, val failing: MutableSet<Int> = mutableSetOf()) : LibrarySource {
	val starts = mutableListOf<Int>()

	override suspend fun page(start: Int, limit: Int): LibrarySourcePage {
		starts += start
		if (failing.remove(start)) error("Page $start failed")
		return LibrarySourcePage(items.drop(start).take(limit), items.size)
	}
}

/**
 * Serves [items] like [PagerSource], but every page takes its time on the server ([delays] by start, else
 * [defaultDelay]); counts how many pages are on their way at once and which ones came back.
 */
private class SlowSource(
	val items: List<BaseItemDto>,
	val defaultDelay: Long = 100,
	/** The total the server tells, which may be more than it has. */
	val counted: Int = items.size,
) : LibrarySource {
	val delays = mutableMapOf<Int, Long>()
	val failing = mutableSetOf<Int>()
	val starts = mutableListOf<Int>()
	val limits = mutableListOf<Int>()
	val finished = mutableListOf<Int>()
	private var running = 0
	var mostRunning = 0

	override suspend fun page(start: Int, limit: Int): LibrarySourcePage {
		starts += start
		limits += limit
		running++
		mostRunning = maxOf(mostRunning, running)
		try {
			delay(delays[start] ?: defaultDelay)
			if (failing.remove(start)) error("Page $start failed")
			finished += start
			return LibrarySourcePage(items.drop(start).take(limit), counted)
		} finally {
			running--
		}
	}
}

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryPagerTests : FunSpec({
	fun TestScope.pager(pageSize: Int = 10, version: String = "v1") =
		LibraryPager(pagerFactory(version), this, pageSize, EmptyCoroutineContext)

	test("the first page brings the cards and the total of the query") {
		runTest {
			val pager = pager()
			val source = PagerSource(pagerItems(25))

			pager.load(source)
			pager.state.value.loading shouldBe true
			advanceUntilIdle()

			val page = pager.state.value
			page.entries.size shouldBe 10
			page.total shouldBe 25
			page.loading shouldBe false
			page.generation shouldBe 1
			page.entries.first().model.key shouldBe source.items.first().id.toString()
		}
	}

	test("a jump after the first page failed loads from the start, not behind the cards of the last visit") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(60))
			source.failing += 0
			pager.load({ source.items.take(8).reversed() }, source)
			advanceUntilIdle()
			pager.state.value.stored shouldBe true

			pager.loadThrough(20) shouldBe 20
			val page = pager.state.value
			page.stored shouldBe false
			page.entries.map { it.id } shouldBe source.items.take(page.entries.size).map { it.id }
		}
	}

	test("a card that leaves before the server answered does not make the list look complete") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(30))
			source.failing += 0
			pager.load({ source.items.take(8) }, source)
			advanceUntilIdle()

			pager.replace(source.items[3].id, null)
			pager.state.value.total shouldBe -1
			pager.loadMore() shouldBe true
			advanceUntilIdle()
			pager.state.value.total shouldBe 30
		}
	}

	test("the next page loads about 100 / 1.7 items before the end, one at a time") {
		runTest {
			val pager = pager(pageSize = 100)
			val source = PagerSource(pagerItems(250))
			pager.load(source)
			advanceUntilIdle()

			// 100 loaded: 100 - 58 = 42 is the first position that loads more
			pager.loadMoreIfNeeded(41)
			source.starts shouldBe listOf(0)
			pager.loadMoreIfNeeded(42)
			pager.loadMoreIfNeeded(43)
			advanceUntilIdle()

			source.starts shouldBe listOf(0, 100)
			pager.state.value.entries.size shouldBe 200
		}
	}

	test("nothing loads once every item is there") {
		runTest {
			val pager = pager()
			val source = PagerSource(pagerItems(8))
			pager.load(source)
			advanceUntilIdle()

			pager.state.value.fullyLoaded shouldBe true
			pager.loadMoreIfNeeded(7)
			advanceUntilIdle()
			source.starts shouldBe listOf(0)
		}
	}

	test("a card that leaves while the next page loads takes no other with it") {
		runTest {
			val pager = pager()
			val all = pagerItems(25)
			var server = all
			pager.load { start, limit ->
				val answer = LibrarySourcePage(server.drop(start).take(limit), server.size)
				delay(100)
				answer
			}
			advanceUntilIdle()

			// The server left it out already when the page was asked for
			server = all - all[4]
			pager.loadMore()
			runCurrent()
			pager.replace(all[4].id, null)
			advanceUntilIdle()
			pager.state.value.entries.map { it.id } shouldBe server.take(19).map { it.id }
			pager.loadMore()
			advanceUntilIdle()
			pager.state.value.entries.map { it.id } shouldBe server.map { it.id }
			pager.state.value.fullyLoaded shouldBe true
		}
	}

	test("an item sent twice does not keep the end open for ever") {
		runTest {
			val pager = pager()
			val all = pagerItems(16)
			var server = all.drop(1)
			var requests = 0
			pager.load { start, limit ->
				requests++
				LibrarySourcePage(server.drop(start).take(limit), server.size)
			}
			advanceUntilIdle()

			// A new item in front moves all others on
			server = all
			repeat(2) {
				pager.loadMore()
				advanceUntilIdle()
			}
			pager.state.value.entries.size shouldBe 15
			requests shouldBe 3
			pager.loadMore() shouldBe false
		}
	}

	test("after a failed page the next step near the end tries it again") {
		runTest {
			val pager = pager()
			val source = PagerSource(pagerItems(30), failing = mutableSetOf(10))
			pager.load(source)
			advanceUntilIdle()

			pager.loadMoreIfNeeded(6)
			advanceUntilIdle()
			pager.state.value.error.shouldNotBeNull()
			pager.state.value.entries.size shouldBe 10

			pager.loadMoreIfNeeded(7)
			advanceUntilIdle()
			pager.state.value.error.shouldBeNull()
			pager.state.value.entries.size shouldBe 20
			source.starts shouldBe listOf(0, 10, 10)
		}
	}

	test("loading more at the end tries a failed page again without a focus change, once at a time") {
		runTest {
			val pager = pager()
			pager.loadMore() shouldBe false
			val source = PagerSource(pagerItems(30), failing = mutableSetOf(10))
			pager.load(source)
			advanceUntilIdle()
			pager.loadMoreIfNeeded(9)
			advanceUntilIdle()
			pager.state.value.error.shouldNotBeNull()

			pager.loadMore() shouldBe true
			pager.loadMore() shouldBe true
			advanceUntilIdle()
			pager.state.value.entries.size shouldBe 20
			source.starts shouldBe listOf(0, 10, 10)

			pager.loadMore() shouldBe true
			advanceUntilIdle()
			pager.state.value.fullyLoaded shouldBe true
			pager.loadMore() shouldBe false
			source.starts shouldBe listOf(0, 10, 10, 20)
		}
	}

	test("retry loads the failed first page again") {
		runTest {
			val pager = pager()
			val source = PagerSource(pagerItems(5), failing = mutableSetOf(0))
			pager.load(source)
			advanceUntilIdle()
			pager.state.value.error.shouldNotBeNull()

			pager.retry()
			advanceUntilIdle()
			pager.state.value.entries.size shouldBe 5
		}
	}

	test("items the server sends twice are left out, so keys stay unique") {
		runTest {
			val pager = pager()
			val items = pagerItems(15)
			// The order changed between two pages: item 9 comes again on the second page
			val source = LibrarySource { start, limit ->
				val page = if (start == 0) items.take(10) else listOf(items[9]) + items.drop(10).take(limit - 1)
				LibrarySourcePage(page, 15)
			}
			pager.load(source)
			advanceUntilIdle()
			pager.loadMoreIfNeeded(9)
			advanceUntilIdle()

			val keys = pager.state.value.entries.map { it.model.key }
			keys.size shouldBe 15
			keys.toSet().size shouldBe 15
		}
	}

	test("the answer of an outdated query is dropped") {
		runTest {
			val pager = pager()
			val gate = CompletableDeferred<Unit>()
			val old = LibrarySource { _, _ ->
				gate.await()
				LibrarySourcePage(pagerItems(3), 3)
			}
			val new = PagerSource(pagerItems(2))

			pager.load(old)
			advanceUntilIdle()
			pager.load(new)
			gate.complete(Unit)
			advanceUntilIdle()

			pager.state.value.entries.map { it.item } shouldBe new.items
			pager.state.value.generation shouldBe 2
		}
	}

	test("the first page loaded again is merged by id, a short one ends the list") {
		val factory = pagerFactory("v1")
		fun entries(items: List<BaseItemDto>) = items.map { factory.create(it, it.id.toString()) }
		val items = pagerItems(25)
		val loaded = entries(items.take(20))

		// A new item first pushes item 9 off the first page: it stays, behind it the second page as it was
		val added = pagerItems(1)
		val fresh = entries(added + items.take(9))
		mergeLibraryFirstPage(loaded, fresh, ended = false).map { it.item } shouldBe added + items.take(20)
		mergeLibraryFirstPage(loaded, fresh, ended = false).first() shouldBeSameInstanceAs fresh.first()

		// Item 3 left the query: item 10 moves up into the first page and is not there twice
		val moved = entries(items.take(3) + items.slice(4..10))
		mergeLibraryFirstPage(loaded, moved, ended = false).map { it.item } shouldBe items.take(3) + items.slice(4..19)

		// Item 9 was watched in an unwatched grid: it lies before item 10, which the fresh page holds, so it leaves
		val watched = entries(items.take(9) + items[10])
		mergeLibraryFirstPage(loaded, watched, ended = false).map { it.item } shouldBe items.take(9) + items.slice(10..19)

		// Fewer than a page: the query ends with it
		val short = entries(items.take(4))
		mergeLibraryFirstPage(loaded, short, ended = true).map { it.item } shouldBe items.take(4)
	}

	test("a card that moves up from a later page to the first is taken out at its old place only") {
		val factory = pagerFactory("v1")
		fun entries(items: List<BaseItemDto>) = items.map { factory.create(it, it.id.toString()) }
		val items = pagerItems(700)
		val loaded = entries(items.take(300))

		// "Last played": item 250 was played and comes first, the first page now ends with item 98
		val fresh = entries(listOf(items[250]) + items.take(99))
		val merged = mergeLibraryFirstPage(loaded, fresh, ended = false).map { it.item }

		merged shouldBe listOf(items[250]) + items.take(250) + items.slice(251..299)
		merged.size shouldBe 300
	}

	test("the first page loaded again keeps unchanged entries, builds changed ones with their key and takes the total") {
		runTest {
			val pager = pager()
			val items = pagerItems(20)
			var served = items
			pager.load(LibrarySource { start, limit -> LibrarySourcePage(served.drop(start).take(limit), served.size) })
			advanceUntilIdle()
			val before = pager.state.value.entries

			val changed = items[1].copy(name = "changed")
			served = listOf(items[0], changed) + items.drop(2) + pagerItems(3)
			var refreshed: Set<UUID>? = null
			launch { refreshed = pager.refreshFirstPage() }
			advanceUntilIdle()

			val entries = pager.state.value.entries
			entries[0] shouldBeSameInstanceAs before[0]
			entries[1].item shouldBeSameInstanceAs changed
			entries[1].model.key shouldBe items[1].id.toString()
			pager.state.value.total shouldBe 23
			pager.state.value.loading shouldBe false
			refreshed shouldBe items.take(10).map { it.id }.toSet()
		}
	}

	test("a first page loaded again is merged off the main thread and made again when the grid changed meanwhile") {
		runTest {
			val items = pagerItems(30)
			var served = items
			val added = pagerItems(2)
			lateinit var pager: LibraryPager
			// Removes a card of the second page while a new card of the fresh first page is built (off the main thread),
			// as an item change on the main thread would meanwhile
			var removals = ArrayDeque<UUID>()
			val factory = LibraryEntryFactory { item, key ->
				if (item in added) removals.removeFirstOrNull()?.let { pager.replace(it, null) }
				pagerFactory("v1").create(item, key)
			}
			pager = LibraryPager(factory, this, 10, EmptyCoroutineContext)
			pager.load(LibrarySource { start, limit -> LibrarySourcePage(served.drop(start).take(limit), served.size) })
			advanceUntilIdle()
			pager.loadMore()
			advanceUntilIdle()

			// One change while it is made: the merge is made again from the grid with the card removed
			served = listOf(added[0]) + items
			removals = ArrayDeque(listOf(items[15].id))
			var refreshed: Set<UUID>? = null
			launch { refreshed = pager.refreshFirstPage() }
			advanceUntilIdle()
			var page = pager.state.value
			page.entries.map { it.item } shouldBe listOf(added[0]) + items.take(15) + items.slice(16..19)
			page.total shouldBe 31
			refreshed.shouldNotBeNull().size shouldBe 10

			// The grid keeps changing: after a few tries it is merged where it is, nothing gets lost
			served = added.asReversed() + items
			removals = ArrayDeque(listOf(items[16].id, items[17].id, items[18].id))
			refreshed = null
			launch { refreshed = pager.refreshFirstPage() }
			advanceUntilIdle()
			refreshed.shouldNotBeNull()
			page = pager.state.value
			page.entries.map { it.item } shouldBe added.asReversed() + items.take(15) + items[19]
			page.total shouldBe 32
		}
	}

	test("a full first page loaded again with an item sent twice keeps the later pages") {
		runTest {
			val pager = pager()
			val items = pagerItems(30)
			var duplicate = false
			pager.load(LibrarySource { start, limit ->
				val page = items.drop(start).take(limit)
				// The server sends item 0 twice on a full first page: 9 different items, but the query goes on
				LibrarySourcePage(if (duplicate && start == 0) page.take(9) + page[0] else page, items.size)
			})
			advanceUntilIdle()
			pager.loadMore()
			advanceUntilIdle()
			pager.state.value.entries.size shouldBe 20

			duplicate = true
			launch { pager.refreshFirstPage() }
			advanceUntilIdle()

			val page = pager.state.value
			// Item 9 lies after the last card of the fresh page: it stays, and so does the second page
			page.entries.map { it.item } shouldBe items.take(20)
			page.total shouldBe 30
			page.fullyLoaded shouldBe false
		}
	}

	test("a first page loaded again is dropped when a new query came meanwhile") {
		runTest {
			val pager = pager()
			val gate = CompletableDeferred<Unit>()
			var calls = 0
			val old = LibrarySource { _, _ ->
				if (calls++ > 0) gate.await()
				LibrarySourcePage(pagerItems(3), 3)
			}
			pager.load(old)
			advanceUntilIdle()
			var refreshed: Set<UUID>? = emptySet()
			launch { refreshed = pager.refreshFirstPage() }
			advanceUntilIdle()

			val new = PagerSource(pagerItems(2))
			pager.load(new)
			gate.complete(Unit)
			advanceUntilIdle()

			pager.state.value.entries.map { it.item } shouldBe new.items
			refreshed.shouldBeNull()
		}
	}

	test("nothing is loaded again before the first page is there") {
		runTest {
			val pager = pager()
			pager.refreshFirstPage().shouldBeNull()
			val source = PagerSource(pagerItems(5), failing = mutableSetOf(0))
			pager.load(source)
			advanceUntilIdle()
			pager.refreshFirstPage().shouldBeNull()
			source.starts shouldBe listOf(0)
		}
	}

	test("a removed item lowers the total, a changed one keeps its key") {
		runTest {
			val pager = pager()
			val source = PagerSource(pagerItems(20))
			pager.load(source)
			advanceUntilIdle()
			val first = source.items[0]
			val second = source.items[1]

			pager.replace(first.id, null)
			pager.state.value.entries.size shouldBe 9
			pager.state.value.total shouldBe 19

			val changed = second.copy(name = "changed")
			pager.replace(second.id, changed)
			val entry = pager.state.value.entries.first()
			entry.item shouldBeSameInstanceAs changed
			entry.model.key shouldBe second.id.toString()
		}
	}

	test("rebuilding makes every card anew with the same keys and without a query") {
		runTest {
			var version = "v1"
			val pager = LibraryPager(
				{ item, key -> pagerFactory(version).create(item, key) },
				this,
				10,
				EmptyCoroutineContext,
			)
			val source = PagerSource(pagerItems(10))
			pager.load(source)
			advanceUntilIdle()
			val keys = pager.state.value.entries.map { it.model.key }

			version = "v2"
			pager.rebuild()
			advanceUntilIdle()

			pager.state.value.entries.map { it.model.key } shouldBe keys
			pager.state.value.entries.map { it.model.title }.toSet() shouldBe setOf("v2")
			source.starts shouldBe listOf(0)
		}
	}

	test("a page built while the layout changes is built again, so no card keeps the old style") {
		runTest {
			var version = "v1"
			var built = 0
			lateinit var pager: LibraryPager
			pager = LibraryPager(
				{ item, key ->
					// The layout changes halfway through the second page
					if (++built == 15) {
						version = "v2"
						pager.rebuild()
					}
					pagerFactory(version).create(item, key)
				},
				this,
				10,
				EmptyCoroutineContext,
			)
			val source = PagerSource(pagerItems(20))
			pager.load(source)
			advanceUntilIdle()
			pager.loadMoreIfNeeded(9)
			advanceUntilIdle()

			val entries = pager.state.value.entries
			entries.size shouldBe 20
			entries.map { it.model.title }.toSet() shouldBe setOf("v2")
			entries.map { it.model.key } shouldBe source.items.map { it.id.toString() }
			source.starts shouldBe listOf(0, 10)
		}
	}

	test("a jump asks for the items up to its card in four requests at once, the one with the card first") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(100))
			pager.load(source)
			advanceUntilIdle()
			// The earlier requests answer last: the grid still takes them in order
			for (start in 10..55 step 15) source.delays[start] = 200L - start
			val begin = currentTime
			// When each page shows as built, before the pages go into the grid
			val builtAt = mutableMapOf<Int, Long>()
			var targetCards: List<LibraryEntry>? = null
			backgroundScope.launch {
				pager.pending.collect { pending ->
					for (start in pending.pages.keys) builtAt.getOrPut(start) { currentTime - begin }
					if (targetCards == null) targetCards = pending.pages[55]
				}
			}

			val result = async { pager.loadThrough(65) }
			advanceUntilIdle()

			result.await() shouldBe 65
			// Six pages of items in four requests of 15, the one with the card first, the one before it next
			source.starts shouldBe listOf(0, 55, 40, 10, 25)
			source.mostRunning shouldBe 4
			val page = pager.state.value
			page.entries.map { it.id } shouldBe source.items.take(70).map { it.id }
			page.loading shouldBe false
			page.total shouldBe 100
			// One wave: as long as the slowest request, instead of one after the other (670 ms) or a second wave for a
			// fifth page
			(currentTime - begin) shouldBe 190
			// The request with the card and the one before it are there before the rest, for their covers
			builtAt[55] shouldBe 145
			builtAt[40] shouldBe 160
			targetCards.shouldNotBeNull()[10].id shouldBe source.items[65].id
			// In the grid now, nothing is on its way any more
			pager.pending.value.pages shouldBe emptyMap()
		}
	}

	test("with the grid's window the cards around the target come first in a small request, the items before in three") {
		runTest {
			val pager = pager(pageSize = 100)
			val source = SlowSource(pagerItems(709))
			pager.load(source)
			advanceUntilIdle()
			// The server takes longer the more items a request holds
			source.delays[534] = 40
			for (start in listOf(100, 244, 389)) source.delays[start] = 120
			val begin = currentTime
			val builtAt = mutableMapOf<Int, Long>()
			backgroundScope.launch {
				pager.pending.collect { pending -> for (start in pending.pages.keys) builtAt.getOrPut(start) { currentTime - begin } }
			}

			val result = async { pager.loadThrough(558, 534..593) }
			advanceUntilIdle()

			result.await() shouldBe 558
			// Exactly the window first, then the rest before it in three equal requests, the nearest first; all at once
			source.starts shouldBe listOf(0, 534, 389, 244, 100)
			source.limits shouldBe listOf(100, 60, 145, 145, 144)
			source.mostRunning shouldBe 4
			// The cards around the target are there long before the rest, the grid takes all in order, nothing after the window
			builtAt[534] shouldBe 40
			(currentTime - begin) shouldBe 120
			pager.state.value.entries.map { it.id } shouldBe source.items.take(594).map { it.id }
			pager.state.value.total shouldBe 709
		}
	}

	test("a window right after the loaded cards is one request, one at the end stops where the server counted") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(60))
			pager.load(source)
			advanceUntilIdle()

			pager.loadThrough(12, 5..24) shouldBe 12
			// From the loaded end, not from the window's start: no item twice
			source.starts shouldBe listOf(0, 10)
			source.limits shouldBe listOf(10, 15)

			pager.loadThrough(55, 40..69) shouldBe 55
			source.starts shouldBe listOf(0, 10, 40, 25)
			source.limits shouldBe listOf(10, 15, 20, 15)
			pager.state.value.fullyLoaded shouldBe true
		}
	}

	test("a window further away than eight pages comes after whole pages that close the distance") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(200))
			pager.load(source)
			advanceUntilIdle()

			pager.loadThrough(150, 140..159) shouldBe 150
			// First a round of eight pages in four requests, then the window and the items before it
			source.starts shouldBe listOf(0, 10, 30, 50, 70, 140, 115, 90)
			source.limits shouldBe listOf(10, 20, 20, 20, 20, 20, 25, 25)
			pager.state.value.entries.map { it.id } shouldBe source.items.take(160).map { it.id }
		}
	}

	test("a card already loaded needs no page, even while another load runs") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(100))
			pager.load(source)
			advanceUntilIdle()
			pager.loadMore()

			val result = async { pager.loadThrough(5) }
			runCurrent()

			result.isCompleted shouldBe true
			result.await() shouldBe 5
			pager.state.value.loading shouldBe true
		}
	}

	test("a jump to a card on the next page waits for it") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(100))
			pager.load(source)
			advanceUntilIdle()
			pager.loadMore()

			val result = async { pager.loadThrough(15) }
			advanceUntilIdle()
			result.await() shouldBe 15
			source.starts shouldBe listOf(0, 10)
		}
	}

	test("a jump beyond the next page drops it and asks for its items at once, without waiting a round trip") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(100))
			pager.load(source)
			advanceUntilIdle()
			// Only the next page is slow, the jump's own requests take the usual time
			source.delays[10] = 1_000
			pager.loadMore()
			runCurrent()
			source.delays.clear()
			val start = currentTime

			val result = async { pager.loadThrough(45, 40 until 50) }
			advanceUntilIdle()
			result.await() shouldBe 45
			// One round trip of the jump's own requests, the next page never came back
			(currentTime - start) shouldBe 100
			source.finished shouldBe listOf(0, 40, 25, 10)
			source.starts shouldBe listOf(0, 10, 40, 25, 10)
			pager.state.value.entries.map { it.id } shouldBe source.items.take(50).map { it.id }
			pager.state.value.loading shouldBe false
		}
	}

	test("a new query drops the pages of a jump on its way") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(100))
			pager.load(source)
			advanceUntilIdle()
			val result = async { pager.loadThrough(65) }
			advanceTimeBy(50)
			val other = SlowSource(pagerItems(30))
			pager.load(other)
			advanceUntilIdle()

			result.await().shouldBeNull()
			// None of its pages shows as on its way for the new query
			pager.pending.value.generation shouldBe 2
			pager.pending.value.pages shouldBe emptyMap()
			source.finished shouldBe listOf(0)
			val page = pager.state.value
			page.generation shouldBe 2
			page.entries.map { it.id } shouldBe other.items.take(10).map { it.id }
		}
	}

	test("one failed page on the way adds none of them, the next step tries again") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(100))
			pager.load(source)
			advanceUntilIdle()
			source.failing += 25
			source.delays[25] = 50

			val result = async { pager.loadThrough(65) }
			advanceUntilIdle()

			result.await().shouldBeNull()
			val page = pager.state.value
			page.entries.size shouldBe 10
			page.error.shouldNotBeNull()
			pager.pending.value.pages shouldBe emptyMap()
			page.loading shouldBe false
			// The other requests, all on their way with it, were stopped once the one at 25 failed
			source.starts.toSet() shouldBe setOf(0, 10, 25, 40, 55)
			source.finished shouldBe listOf(0)

			pager.loadMore() shouldBe true
			advanceUntilIdle()
			pager.state.value.entries.size shouldBe 20
			pager.state.value.error.shouldBeNull()
		}
	}

	test("items repeated between pages on the way to a jump are left out, an empty page ends the list") {
		runTest {
			val pager = pager()
			val unique = pagerItems(35)
			// The server repeats the last item of page 10 at the start of page 20 and counts 50, but has only 36
			val source = SlowSource(unique.take(20) + unique[19] + unique.drop(20), counted = 50)
			pager.load(source)
			advanceUntilIdle()

			val result = async { pager.loadThrough(45) }
			advanceUntilIdle()

			val page = pager.state.value
			page.entries.map { it.id } shouldBe unique.map { it.id }
			page.total shouldBe 35
			page.fullyLoaded shouldBe true
			result.await() shouldBe 34
		}
	}

	test("the first pager loads item requests with its api") {
		runTest {
			// The request itself runs in the background scope and ends with the test; it must start without an error
			val pager = LibraryPager(mockk<ApiClient>(), mockk(), CardListStyle(), backgroundScope)
			pager.state.value.generation shouldBe 0

			pager.load(GetItemsRequest())

			pager.state.value.generation shouldBe 1
			pager.state.value.loading shouldBe true
			pager.state.value.error.shouldBeNull()
		}
	}

	/** The item ranges [source] was asked for, in order. */
	fun SlowSource.asked(): List<IntRange> = starts.zip(limits) { start, limit -> start until start + limit }

	/** Every grid index of [count] items was asked for exactly once. */
	fun SlowSource.askedOnce(count: Int) {
		asked().flatMap { it.toList() }.filter { it < count }.sorted() shouldBe (0 until count).toList()
	}

	test("the background loads the rest in big requests two at a time, each round goes into the grid in one step") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(200))
			pager.load(source)
			advanceUntilIdle()
			val sizes = mutableListOf<Int>()
			val watch = launch { pager.state.collect { sizes += it.entries.size } }

			pager.loadInBackground(limit = 130)
			advanceUntilIdle()

			// Up to 4 pages per request: 10+40, 50+40 side by side, then the 40 up to the limit
			source.asked() shouldBe listOf(0 until 10, 10 until 50, 50 until 90, 90 until 130)
			source.mostRunning shouldBe 2
			sizes.distinct() shouldBe listOf(10, 90, 130)
			val page = pager.state.value
			page.entries.map { it.id } shouldBe source.items.take(130).map { it.id }
			page.total shouldBe 200
			page.loading shouldBe false
			page.error.shouldBeNull()
			watch.cancel()
		}
	}

	test("the background loads up to the end in equal parts") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(70))
			pager.load(source)
			advanceUntilIdle()

			pager.loadInBackground(limit = 3_000)
			advanceUntilIdle()

			source.asked() shouldBe listOf(0 until 10, 10 until 40, 40 until 70)
			pager.state.value.fullyLoaded shouldBe true
		}
	}

	test("the background waits for a load that runs and for its gate, a new query stops it without a late answer") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(100))
			pager.load(source)
			val open = CompletableDeferred<Unit>()
			pager.loadInBackground(limit = 1_000) { open.await() }
			advanceUntilIdle()
			source.asked() shouldBe listOf(0 until 10)

			open.complete(Unit)
			pager.loadMore()
			runCurrent()
			// The next page goes first, the background round follows it
			source.asked() shouldBe listOf(0 until 10, 10 until 20)
			advanceTimeBy(150)
			source.asked().drop(2) shouldBe listOf(20 until 60, 60 until 100)

			val other = SlowSource(pagerItems(30))
			pager.load(other)
			advanceUntilIdle()
			source.finished shouldBe listOf(0, 10)
			pager.state.value.entries.map { it.id } shouldBe other.items.take(10).map { it.id }
			other.asked() shouldBe listOf(0 until 10)
		}
	}

	test("a jump while the background loads waits for its requests and asks for the rest beside them, nothing twice") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(200))
			pager.load(source)
			advanceUntilIdle()
			pager.loadInBackground(limit = 1_000)
			advanceTimeBy(50)
			source.asked().drop(1) shouldBe listOf(10 until 50, 50 until 90)
			val start = currentTime

			var landed = 0L
			val result = async { pager.loadThrough(120, 115 until 125).also { landed = currentTime } }
			runCurrent()
			// The window first, the items between the background requests and it beside them: four on their way at most
			source.asked().drop(3) shouldBe listOf(115 until 125, 90 until 115)
			advanceUntilIdle()
			result.await() shouldBe 120
			landed - start shouldBe 100
			source.mostRunning shouldBe 4
			// The background went on after the jump, from where it ended
			source.askedOnce(200)
			pager.state.value.entries.map { it.id } shouldBe source.items.map { it.id }
		}
	}

	test("a jump to a card the background asks for already only waits for its requests up to it") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(200))
			pager.load(source)
			advanceUntilIdle()
			pager.loadInBackground(limit = 90)
			advanceTimeBy(50)

			val result = async { pager.loadThrough(30, 25 until 35) }
			advanceTimeBy(51)
			result.await() shouldBe 30
			source.asked() shouldBe listOf(0 until 10, 10 until 50, 50 until 90)
			advanceUntilIdle()
			pager.state.value.entries.size shouldBe 90
		}
	}

	test("the next page waits for the background request that asks for it") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(200))
			pager.load(source)
			advanceUntilIdle()
			pager.loadInBackground(limit = 90)
			advanceTimeBy(50)

			pager.loadMoreIfNeeded(9)
			pager.loadMore() shouldBe true
			advanceUntilIdle()
			source.asked() shouldBe listOf(0 until 10, 10 until 50, 50 until 90)
			pager.state.value.entries.map { it.id } shouldBe source.items.take(90).map { it.id }
			pager.state.value.loading shouldBe false
		}
	}

	test("after the next page took the first background request, the page after it waits for the second, nothing twice") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(200))
			// The second request of the round comes long after the first
			source.delays[50] = 300
			pager.load(source)
			advanceUntilIdle()
			pager.loadInBackground(limit = 1_000)
			advanceTimeBy(50)

			pager.loadMore() shouldBe true
			advanceTimeBy(60)
			pager.state.value.entries.size shouldBe 50
			pager.loadMore() shouldBe true
			runCurrent()
			source.asked() shouldBe listOf(0 until 10, 10 until 50, 50 until 90)

			advanceUntilIdle()
			source.askedOnce(200)
			pager.state.value.entries.map { it.id } shouldBe source.items.map { it.id }
		}
	}

	test("a second jump into the background request after the one the first jump took waits for it, nothing twice") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(200))
			source.delays[50] = 300
			pager.load(source)
			advanceUntilIdle()
			pager.loadInBackground(limit = 1_000)
			advanceTimeBy(50)

			val first = async { pager.loadThrough(30, 25 until 35) }
			advanceTimeBy(60)
			first.await() shouldBe 30
			pager.state.value.entries.size shouldBe 50

			val second = async { pager.loadThrough(70, 65 until 75) }
			runCurrent()
			source.asked() shouldBe listOf(0 until 10, 10 until 50, 50 until 90)
			advanceUntilIdle()
			second.await() shouldBe 70
			source.askedOnce(200)
			pager.state.value.entries.map { it.id } shouldBe source.items.map { it.id }
		}
	}

	test("a failed background request ends the background quietly, what came before goes in, the pages load as before") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(200))
			pager.load(source)
			advanceUntilIdle()
			source.failing += 50
			source.delays[50] = 50

			pager.loadInBackground(limit = 1_000)
			advanceUntilIdle()
			source.asked() shouldBe listOf(0 until 10, 10 until 50, 50 until 90)
			val page = pager.state.value
			page.entries.size shouldBe 50
			page.error.shouldBeNull()
			page.loading shouldBe false

			pager.loadMore() shouldBe true
			advanceUntilIdle()
			source.asked().last() shouldBe (50 until 60)
			pager.state.value.entries.size shouldBe 60
		}
	}

	test("a jump whose background request fails asks for those items itself") {
		runTest {
			val pager = pager()
			val source = SlowSource(pagerItems(200))
			pager.load(source)
			advanceUntilIdle()
			source.failing += 10
			pager.loadInBackground(limit = 1_000)
			advanceTimeBy(50)

			val result = async { pager.loadThrough(60) }
			advanceUntilIdle()
			result.await() shouldBe 60
			source.asked().filter { it.first == 10 }.size shouldBe 2
			pager.state.value.error.shouldBeNull()
			pager.state.value.entries.map { it.id } shouldBe source.items.take(pager.state.value.entries.size).map { it.id }
		}
	}

	test("a card removed or a first page merged during a round leave its answers out, the next round goes on from the end") {
		runTest {
			val pager = pager()
			val items = pagerItems(100)
			val source = SlowSource(items)
			pager.load(source)
			advanceUntilIdle()
			pager.loadInBackground(limit = 1_000)
			advanceTimeBy(50)

			val removed = items[3]
			pager.replace(removed.id, null)
			advanceUntilIdle()

			val page = pager.state.value
			page.entries.map { it.id } shouldBe items.filter { it != removed }.map { it.id }
			// The answer to the end had nothing new: the list is over, it is not asked for again and again
			page.total shouldBe 99
			// The first round came after the removal and went nowhere, the next one asked again from the end
			source.asked().drop(1).first() shouldBe (10 until 50)
			source.asked().drop(3).first().first shouldBe 9

			val fresh = pager.refreshFirstPage()
			fresh.shouldNotBeNull()
			pager.state.value.entries.size shouldBe 100
			pager.state.value.total shouldBe 100
		}
	}

	test("cards loaded in the background and rebuilt cards are built without placeholders, shown pages with them") {
		runTest {
			val withPlaceholder = mutableListOf<String>()
			val ahead = mutableListOf<String>()
			val factory = object : LibraryEntryFactory {
				override fun create(item: BaseItemDto, key: String): LibraryEntry {
					withPlaceholder += key
					return pagerFactory("v1").create(item, key)
				}

				override fun createAhead(item: BaseItemDto, key: String): LibraryEntry {
					ahead += key
					return pagerFactory("v1").create(item, key)
				}
			}
			val pager = LibraryPager(factory, this, 10, EmptyCoroutineContext)
			val source = SlowSource(pagerItems(300))
			pager.load(source)
			advanceUntilIdle()
			pager.loadInBackground(limit = 3_000)
			advanceUntilIdle()

			pager.state.value.fullyLoaded shouldBe true
			val keys = source.items.map { it.id.toString() }
			withPlaceholder shouldBe keys.take(10)
			ahead shouldBe keys.drop(10)

			ahead.clear()
			pager.rebuild()
			advanceUntilIdle()
			withPlaceholder.size shouldBe 10
			ahead.sorted() shouldBe keys.sorted()
		}
	}

	test("cards a background round built before a new layout are built again before they go in") {
		runTest {
			var version = "v1"
			val factory = LibraryEntryFactory { item, key -> pagerFactory(version).create(item, key) }
			val pager = LibraryPager(factory, this, 10, EmptyCoroutineContext)
			val source = SlowSource(pagerItems(90))
			// The first request of the round is built long before the second comes
			source.delays[10] = 50
			pager.load(source)
			advanceUntilIdle()
			pager.loadInBackground(limit = 1_000)
			advanceTimeBy(60)

			version = "v2"
			pager.rebuild()
			advanceUntilIdle()
			pager.state.value.entries.map { it.model.title }.distinct() shouldBe listOf("v2")
			pager.state.value.entries.size shouldBe 90
		}
	}

})
