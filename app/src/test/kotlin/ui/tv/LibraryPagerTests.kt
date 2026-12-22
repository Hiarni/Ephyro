package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.tv.card.CardListStyle
import org.jellyfin.androidtv.ui.tv.card.CardModel
import org.jellyfin.androidtv.ui.tv.library.LibraryEntry
import org.jellyfin.androidtv.ui.tv.library.LibraryEntryFactory
import org.jellyfin.androidtv.ui.tv.library.LibraryPager
import org.jellyfin.androidtv.ui.tv.library.LibrarySource
import org.jellyfin.androidtv.ui.tv.library.LibrarySourcePage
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
})
