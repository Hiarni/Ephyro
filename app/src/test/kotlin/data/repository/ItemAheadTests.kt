package org.jellyfin.androidtv.data.repository

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.ui.tv.detailItem
import org.jellyfin.androidtv.ui.tv.library.aheadMediaDetailsLoader
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSourceInfo
import java.io.IOException
import java.time.Instant
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class ItemAheadTests : FunSpec({
	class Setup(val scope: TestScope) {
		val refresh = DataRefreshService()
		val asked = mutableListOf<UUID>()
		var user = "me"
		var wait: CompletableDeferred<Unit>? = null
		val now: Instant get() = Instant.ofEpochMilli(scope.testScheduler.currentTime)
		val ahead = ItemAhead(scope.backgroundScope, { user }, refresh, { now }) { id ->
			asked += id
			wait?.await()
			items.getValue(id)
		}
		val items = mutableMapOf<UUID, BaseItemDto>()

		fun item(kind: BaseItemKind = BaseItemKind.MOVIE) = detailItem(kind).copy(id = UUID.randomUUID()).also { items[it.id] = it }

		fun settle(ms: Long = ITEM_AHEAD_DELAY_MS + 1) {
			scope.testScheduler.advanceTimeBy(ms)
			scope.testScheduler.runCurrent()
		}

		fun rest(item: BaseItemDto) {
			ahead.onRest(item)
			settle()
		}
	}

	fun ahead(block: suspend Setup.() -> Unit) = runTest { Setup(this).block() }

	test("cards on the way are not asked for, only the one the focus rests on") {
		ahead {
			val items = List(3) { item() }
			items.forEach { ahead.onRest(it); settle(100) }
			settle()
			asked shouldContainExactly listOf(items.last().id)
			ahead.take(items.last().id)?.item shouldBe items.last()
			ahead.take(items.first().id).shouldBeNull()
		}
	}

	test("what has a page of its own is not loaded ahead") {
		ahead {
			rest(item(BaseItemKind.MUSIC_ALBUM))
			rest(item(BaseItemKind.PLAYLIST))
			asked.shouldBeEmpty()
		}
	}

	test("going back and forth asks once") {
		ahead {
			val (first, second) = List(2) { item() }
			listOf(first, second, first).forEach(::rest)
			asked shouldContainExactly listOf(first.id, second.id)
		}
	}

	test("after something was played or marked, and for another user, it is asked for again") {
		ahead {
			val item = item()
			rest(item)
			refresh.lastPlayback = now
			ahead.take(item.id).shouldBeNull()
			rest(item)
			refresh.lastFavoriteUpdate = now
			ahead.take(item.id).shouldBeNull()
			rest(item)
			user = "you"
			ahead.take(item.id).shouldBeNull()
		}
	}

	test("a title marked as watched in the menu of its card is asked for again") {
		ahead {
			val item = item()
			rest(item)
			refresh.lastMoviePlayback = now
			ahead.take(item.id).shouldBeNull()
			rest(item)
			refresh.lastTvPlayback = now
			ahead.take(item.id).shouldBeNull()
		}
	}

	test("the media details of a title that did not come are asked for again instead of missing") {
		ahead {
			val loader = aheadMediaDetailsLoader(ahead)
			val source = mockk<MediaSourceInfo>()
			val item = item().copy(mediaSources = listOf(source)).also { items.remove(it.id) }
			shouldThrow<IOException> { loader.load(item.id) }
			items[item.id] = item
			loader.load(item.id) shouldBe source
		}
	}

	test("the header and the details page share one request") {
		ahead {
			val item = item()
			wait = CompletableDeferred()
			val header = scope.async { ahead.item(item.id) }
			settle()
			val page = scope.async { ahead.take(item.id) }
			settle()
			requireNotNull(wait).complete(Unit)
			header.await() shouldBe item
			page.await()?.item shouldBe item
			asked shouldContainExactly listOf(item.id)
		}
	}

	test("whoever waits for a card the focus left gets nothing instead of an error") {
		ahead {
			val (first, second) = List(2) { item() }
			wait = CompletableDeferred()
			val page = scope.async { ahead.item(first.id) }
			settle()
			rest(second)
			page.await().shouldBeNull()
		}
	}
})
