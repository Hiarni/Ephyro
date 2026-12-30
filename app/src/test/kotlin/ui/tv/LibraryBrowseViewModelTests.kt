package org.jellyfin.androidtv.ui.tv

import org.jellyfin.androidtv.ui.tv.rows.ROW_RETRY_DELAYS_MS
import androidx.lifecycle.viewModelScope
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.ui.browsing.SortOption
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.userData
import org.jellyfin.androidtv.ui.tv.card.CardModel
import org.jellyfin.androidtv.ui.tv.focus.AnchorKeys
import org.jellyfin.androidtv.ui.tv.focus.anchorKeys
import org.jellyfin.androidtv.ui.tv.library.FIRST_PAGE_RETRY_DELAYS_MS
import org.jellyfin.androidtv.ui.tv.library.LibraryBrowseViewModel
import org.jellyfin.androidtv.ui.tv.library.LibraryChanges
import org.jellyfin.androidtv.ui.tv.library.LibraryEntry
import org.jellyfin.androidtv.ui.tv.library.LibraryEntryFactory
import org.jellyfin.androidtv.ui.tv.library.LibraryFirstCards
import org.jellyfin.androidtv.ui.tv.library.LibraryItemLoader
import org.jellyfin.androidtv.ui.tv.library.LibraryLetterIndex
import org.jellyfin.androidtv.ui.tv.library.LibraryMediaDetailsLoader
import org.jellyfin.androidtv.ui.tv.library.MEDIA_DETAILS_DELAY_MS
import org.jellyfin.androidtv.ui.tv.library.hasLibraryMediaDetails
import org.jellyfin.androidtv.ui.tv.library.LETTER_INDEX_DELAY_MS
import org.jellyfin.androidtv.ui.tv.library.LibraryNameRange
import org.jellyfin.androidtv.ui.tv.library.LibraryQueryKind
import org.jellyfin.androidtv.ui.tv.library.LibraryQueryState
import org.jellyfin.androidtv.ui.tv.library.LibraryRefreshSignals
import org.jellyfin.androidtv.ui.tv.library.RESUME_REFRESH_DELAY_MS
import org.jellyfin.androidtv.ui.tv.library.LibrarySettings
import org.jellyfin.androidtv.ui.tv.library.LibrarySettingsAccess
import org.jellyfin.androidtv.ui.tv.library.LibrarySettingsState
import org.jellyfin.androidtv.ui.tv.library.LibrarySource
import org.jellyfin.androidtv.ui.tv.library.LibrarySourceFactory
import org.jellyfin.androidtv.ui.tv.library.LibrarySourcePage
import org.jellyfin.androidtv.ui.tv.library.libraryFocusAfterChange
import org.jellyfin.androidtv.ui.tv.library.libraryLetterRange
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.SortOrder
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.cancellation.CancellationException

private fun movie(favorite: Boolean = false, played: Boolean = false) = BaseItemDto(
	id = UUID.randomUUID(),
	type = BaseItemKind.MOVIE,
	userData = userData(favorite = favorite, played = played),
)

private class Save(val favorites: Boolean, val unwatched: Boolean, val sortBy: ItemSortBy, val sortOrder: SortOrder)

private class FakeSettings(var result: LibrarySettings?) : LibrarySettingsAccess {
	val loads = mutableListOf<String>()
	val saves = mutableListOf<Save>()

	override suspend fun load(preferencesId: String): LibrarySettings? {
		loads += preferencesId
		return result
	}

	override fun saveFilters(preferencesId: String, favorites: Boolean, unwatched: Boolean, sortBy: ItemSortBy, sortOrder: SortOrder) {
		saves += Save(favorites, unwatched, sortBy, sortOrder)
	}
}

private class FakeSignals(var deleted: UUID? = null) : LibraryRefreshSignals {
	var taken = 0

	override fun deletedItemId(): UUID? = deleted
	override fun takeDeletedItemId(): UUID? = deleted.also {
		deleted = null
		taken++
	}

	val changed = MutableStateFlow<Set<UUID>?>(emptySet())
	override val changes: Flow<Any?> = changed
	override suspend fun awaitPlaybackReported() = Unit
	override fun takeChanges() = LibraryChanges(changed.value.orEmpty(), any = changed.value == null)
}

/**
 * Serves [items] as they are when a page is asked for (the server changes meanwhile); the pages in [failing] fail once.
 * Counts names in a range like the server, by the lower case name.
 */
private class FakeSources(var items: List<BaseItemDto>) : LibrarySourceFactory {
	val queries = mutableListOf<LibraryQueryState>()
	val starts = mutableListOf<Int>()
	val limits = mutableListOf<Int>()
	val failing = mutableSetOf<Int>()
	val counts = mutableListOf<LibraryNameRange>()
	var countFails = false

	/** Time every page takes on the server, 0 for none. */
	var pageDelay = 0L

	/** Time single pages take by their start, instead of [pageDelay]. */
	val pageDelays = mutableMapOf<Int, Long>()

	/** Time a count takes on the server. */
	var countDelay = 0L

	/** Whether the source serves the letter index ([LibrarySource.sortNames]), how long it takes and whether it fails. */
	var names = false
	var namesDelay = 0L
	var namesFail = false
	var nameRequests = 0

	override fun create(folder: BaseItemDto, kind: LibraryQueryKind, query: LibraryQueryState): LibrarySource {
		queries += query
		return object : LibrarySource {
			override suspend fun page(start: Int, limit: Int): LibrarySourcePage {
				starts += start
				limits += limit
				val wait = pageDelays[start] ?: pageDelay
				if (wait > 0) delay(wait)
				if (failing.remove(start)) error("Page $start failed")
				return LibrarySourcePage(items.drop(start).take(limit), items.size)
			}

			override suspend fun count(range: LibraryNameRange): Int {
				counts += range
				if (countDelay > 0) delay(countDelay)
				if (countFails) error("Count failed")
				return items.count { item ->
					val name = item.name.orEmpty().lowercase()
					(range.lessThan == null || name < range.lessThan) &&
						(range.startsWithOrGreater == null || name >= range.startsWithOrGreater)
				}
			}

			override suspend fun sortNames(): List<String>? {
				if (!names) return null
				nameRequests++
				if (namesDelay > 0) delay(namesDelay)
				if (namesFail) error("Names failed")
				return items.map { it.sortName ?: it.name.orEmpty() }
			}
		}
	}
}

/** The first cards of the last visit. */
private class FakeFirstCards(var items: List<BaseItemDto>? = null) : LibraryFirstCards {
	var reads = 0

	override suspend fun read() = items.also { reads++ }
	override suspend fun write(items: List<BaseItemDto>) {
		this.items = items
	}
}

/** Ten titles for each of the letters A to F, sorted by name. */
private fun titles(): List<BaseItemDto> = ('A'..'F').flatMap { letter ->
	List(10) { BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, name = "$letter title $it") }
}

/** Runs its work on [dispatcher] and counts how often work came. */
private class CountingDispatcher(private val dispatcher: CoroutineDispatcher) : CoroutineDispatcher() {
	var dispatches = 0

	override fun dispatch(context: CoroutineContext, block: Runnable) {
		dispatches++
		dispatcher.dispatch(context, block)
	}
}

private class FakeLoader : LibraryItemLoader {
	val results = mutableMapOf<UUID, () -> BaseItemDto>()
	val loads = mutableListOf<UUID>()

	override suspend fun load(id: UUID): BaseItemDto {
		loads += id
		return checkNotNull(results[id]) { "Unexpected load" }()
	}
}

/** Media details of every title it is asked for, after [delayMs]; remembers the titles asked for and those cancelled. */
private class FakeDetails : LibraryMediaDetailsLoader {
	val loads = mutableListOf<UUID>()
	val cancelled = mutableListOf<UUID>()
	val sources = mutableMapOf<UUID, MediaSourceInfo>()
	var delayMs = 0L
	var fail = false

	override suspend fun load(id: UUID): MediaSourceInfo? {
		loads += id
		try {
			if (delayMs > 0) delay(delayMs)
		} catch (error: CancellationException) {
			cancelled += id
			throw error
		}
		if (fail) error("Details failed")
		return sources.getOrPut(id) { mockk(relaxed = true) }
	}
}

/** Films that have media details (videos, not folders). */
private fun videos(count: Int) = List(count) { BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, mediaType = MediaType.VIDEO) }

private fun entries(version: String) = LibraryEntryFactory { item, key ->
	LibraryEntry(item, BaseItemDtoBaseRowItem(item, staticHeight = true), CardModel(key, item.id, version, null, null, null, 0f, 0f, 0))
}

/** Counts the cards built for the screen and those built ahead of it, without their placeholder. */
private class CountingEntries : LibraryEntryFactory {
	private val cards = entries("counted")
	var shown = 0
	var ahead = 0

	override fun create(item: BaseItemDto, key: String) = cards.create(item, key).also { shown++ }
	override fun createAhead(item: BaseItemDto, key: String) = cards.create(item, key).also { ahead++ }
}

private class Harness(
	settings: LibrarySettings? = LibrarySettings(),
	items: List<BaseItemDto> = List(30) { movie() },
	kind: LibraryQueryKind = LibraryQueryKind.ITEMS,
	factory: LibraryEntryFactory? = entries("v1"),
	pageSize: Int = 10,
	workContext: CoroutineContext = EmptyCoroutineContext,
	val details: FakeDetails = FakeDetails(),
	/** Titles that load in the background; none by default, so the pages load only on the way. */
	backgroundLimit: Int = 0,
	val store: FakeFirstCards = FakeFirstCards(),
	pageDelay: Long = 0,
) {
	val folder = BaseItemDto(
		id = UUID.randomUUID(),
		type = BaseItemKind.COLLECTION_FOLDER,
		collectionType = if (kind == LibraryQueryKind.ITEMS) CollectionType.MOVIES else CollectionType.MUSIC,
		displayPreferencesId = "prefs",
	)
	val settings = FakeSettings(settings)
	val signals = FakeSignals()
	val sources = FakeSources(items).also { it.pageDelay = pageDelay }
	val loader = FakeLoader()
	val viewModel = LibraryBrowseViewModel(
		folder = folder,
		kind = kind,
		sources = sources,
		settingsAccess = this.settings,
		refreshSignals = signals,
		itemLoader = loader,
		entryFactory = factory,
		workContext = workContext,
		pageSize = pageSize,
		mediaDetailsLoader = details,
		backgroundLimit = backgroundLimit,
		store = store,
	)

	val items get() = sources.items
	val entries get() = viewModel.page.value.entries
	fun sort(value: ItemSortBy) = viewModel.sortChoices.first { it.value == value }
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun libraryTest(body: suspend TestScope.() -> Unit) {
	val main = StandardTestDispatcher()
	Dispatchers.setMain(main)
	try {
		runTest(main) { body() }
	} finally {
		Dispatchers.resetMain()
	}
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun TestScope.open(harness: Harness = Harness()): Harness {
	runCurrent()
	return harness
}

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryBrowseViewModelTests : FunSpec({
	fun Harness.close() = viewModel.viewModelScope.cancel()

	test("the cards of the last visit show until the server answered, and the focus stays on its card") {
		libraryTest {
			val items = List(30) { movie() }
			// Meanwhile one film came first and one went
			val before = items.drop(1).take(3) + movie()
			val harness = open(Harness(items = items, store = FakeFirstCards(before), pageDelay = 500))
			harness.entries.map { it.item } shouldBe before
			harness.viewModel.page.value.loading shouldBe true
			harness.viewModel.onFocused(1)
			val shown = harness.entries[1]

			advanceTimeBy(501)
			runCurrent()
			harness.entries.map { it.item } shouldBe items.take(10)
			harness.viewModel.page.value.total shouldBe 30
			// Its card did not change, so it is not built again
			harness.viewModel.focusedIndex.value shouldBe 2
			(harness.entries[2] === shown) shouldBe true
			harness.store.items shouldBe items.take(10)
			harness.close()
		}
	}

	test("without the server the cards of the last visit stay until it answers") {
		libraryTest {
			val harness = Harness(store = FakeFirstCards(List(3) { movie() }))
			harness.sources.failing += 0
			open(harness)
			harness.entries.size shouldBe 3
			harness.viewModel.page.value.error.shouldNotBeNull()

			advanceTimeBy(FIRST_PAGE_RETRY_DELAYS_MS.first() + 1)
			// Asked for from the start, not from the end of the old cards
			harness.viewModel.onResumed(firstTime = true)
			runCurrent()
			harness.sources.starts shouldBe listOf(0, 0)
			harness.entries.map { it.item } shouldBe harness.items.take(10)
			harness.close()
		}
	}

	test("filters that end with the visit neither show nor change the kept cards") {
		libraryTest {
			val harness = open()
			val kept = harness.store.items
			harness.viewModel.setGenre("Drama")
			runCurrent()
			harness.store.reads shouldBe 1
			harness.store.items shouldBe kept

			// A new sorting is how it opens the next time
			harness.sources.items = harness.items.reversed()
			harness.viewModel.setGenre(null)
			harness.viewModel.setSort(harness.sort(ItemSortBy.DATE_CREATED))
			runCurrent()
			harness.store.reads shouldBe 1
			harness.store.items shouldBe harness.items.take(10)
			harness.close()
		}
	}

	test("the stored sorting and filters hold before the first query") {
		libraryTest {
			val harness = open(Harness(LibrarySettings(sortBy = ItemSortBy.DATE_CREATED, favorites = true, unwatched = true)))

			harness.settings.loads shouldBe listOf("prefs")
			harness.viewModel.settingsState.value shouldBe LibrarySettingsState.LOADED
			harness.sources.queries.size shouldBe 1
			val query = harness.sources.queries.single()
			query.sort.value shouldBe ItemSortBy.DATE_CREATED
			query.favorites shouldBe true
			query.unwatched shouldBe true
			harness.entries.size shouldBe 10
			harness.close()
		}
	}

	test("nothing is asked for while the preferences load") {
		libraryTest {
			val harness = Harness()
			harness.viewModel.settingsState.value shouldBe LibrarySettingsState.LOADING
			harness.viewModel.toggleFavorites()
			harness.sources.queries.shouldBeEmpty()
			runCurrent()
			harness.viewModel.query.value.favorites shouldBe false
			harness.settings.saves.shouldBeEmpty()
			harness.close()
		}
	}

	test("an unknown sort field on the server sorts by name") {
		libraryTest {
			val harness = open(Harness(LibrarySettings(sortBy = null)))
			harness.sources.queries.single().sort.value shouldBe ItemSortBy.SORT_NAME
			harness.close()
		}
	}

	test("after failed preferences the defaults hold locally and no change is ever saved") {
		libraryTest {
			val harness = open(Harness(settings = null))
			val viewModel = harness.viewModel

			viewModel.settingsState.value shouldBe LibrarySettingsState.FAILED
			viewModel.settings.value shouldBe LibrarySettings()
			harness.sources.queries.single().sort.value shouldBe ItemSortBy.SORT_NAME

			viewModel.toggleFavorites()
			viewModel.toggleUnwatched()
			viewModel.setSort(harness.sort(ItemSortBy.DATE_CREATED))
			runCurrent()

			harness.settings.saves.shouldBeEmpty()
			harness.sources.queries.last().favorites shouldBe true
			harness.sources.queries.last().sort.value shouldBe ItemSortBy.DATE_CREATED
			viewModel.takeSettingsFailedHint() shouldBe true
			viewModel.takeSettingsFailedHint() shouldBe false
			harness.close()
		}
	}

	test("loaded preferences show no hint") {
		libraryTest {
			val harness = open()
			harness.viewModel.takeSettingsFailedHint() shouldBe false
			harness.close()
		}
	}

	test("sorting, favorites and unwatched are saved, every change asks again") {
		libraryTest {
			val harness = open()
			val viewModel = harness.viewModel

			viewModel.toggleFavorites()
			runCurrent()
			viewModel.toggleUnwatched()
			runCurrent()
			viewModel.setSort(harness.sort(ItemSortBy.PREMIERE_DATE))
			runCurrent()

			harness.settings.saves.size shouldBe 3
			val last = harness.settings.saves.last()
			last.favorites shouldBe true
			last.unwatched shouldBe true
			last.sortBy shouldBe ItemSortBy.PREMIERE_DATE
			last.sortOrder shouldBe SortOrder.DESCENDING
			harness.sources.queries.size shouldBe 4
			viewModel.page.value.generation shouldBe 4
			harness.close()
		}
	}

	test("the sorting picked again turns around and is saved so, another one starts its own way") {
		libraryTest {
			val harness = open()
			val viewModel = harness.viewModel

			viewModel.setSort(harness.sort(ItemSortBy.PREMIERE_DATE))
			runCurrent()
			viewModel.setSort(harness.sort(ItemSortBy.PREMIERE_DATE))
			runCurrent()
			harness.settings.saves.map { it.sortOrder } shouldBe listOf(SortOrder.DESCENDING, SortOrder.ASCENDING)
			harness.sources.queries.last().sort.order shouldBe SortOrder.ASCENDING

			viewModel.setSort(harness.sort(ItemSortBy.PREMIERE_DATE))
			viewModel.query.value.sort.order shouldBe SortOrder.DESCENDING
			viewModel.setSort(harness.sort(ItemSortBy.SORT_NAME))
			viewModel.query.value.sort.order shouldBe SortOrder.ASCENDING
			harness.close()
		}
	}

	test("genre and letter filter but are never saved") {
		libraryTest {
			val harness = open()
			val viewModel = harness.viewModel

			viewModel.setGenre("Action")
			runCurrent()
			viewModel.setLetter("B")
			runCurrent()

			harness.settings.saves.shouldBeEmpty()
			harness.sources.queries.last().genre shouldBe "Action"
			harness.sources.queries.last().letter shouldBe "B"
			viewModel.chips.value.activeLetter shouldBe "B"
			harness.close()
		}
	}

	test("the letter filter goes with sorting away from the name and only comes with it") {
		libraryTest {
			val harness = open()
			val viewModel = harness.viewModel

			viewModel.setLetter("C")
			viewModel.setSort(harness.sort(ItemSortBy.DATE_CREATED))
			viewModel.query.value.letter.shouldBeNull()
			viewModel.chips.value.letters shouldBe false

			viewModel.setLetter("D")
			viewModel.query.value.letter.shouldBeNull()

			viewModel.setSort(harness.sort(ItemSortBy.SORT_NAME))
			viewModel.setLetter("E")
			viewModel.query.value.letter shouldBe "E"
			viewModel.setLetter("#")
			viewModel.query.value.letter.shouldBeNull()
			harness.close()
		}
	}

	test("the active letter again turns the letter filter off") {
		libraryTest {
			val harness = open()
			val viewModel = harness.viewModel

			viewModel.setLetter("B")
			viewModel.query.value.letter shouldBe "B"
			viewModel.setLetter("B")
			viewModel.query.value.letter.shouldBeNull()
			viewModel.chips.value.activeLetter.shouldBeNull()
			viewModel.setLetter("B")
			viewModel.query.value.letter shouldBe "B"
			harness.close()
		}
	}

	test("the letter bar jumps to the first title with the letter, loads the pages up to it and filters nothing") {
		libraryTest {
			val harness = open(Harness(items = titles()))
			val viewModel = harness.viewModel

			viewModel.jumpToLetter("D")
			runCurrent()

			harness.sources.counts shouldBe listOf(LibraryNameRange(lessThan = "d"))
			val jump = viewModel.jump.value.shouldNotBeNull()
			jump.letter shouldBe "D"
			jump.index shouldBe 30
			jump.generation shouldBe viewModel.page.value.generation
			harness.entries[30].item.name shouldBe "D title 0"
			// The pages up to the title come side by side, the one with the title first, the one before it next; every
			// title stays
			harness.sources.starts shouldBe listOf(0, 30, 20, 10)
			harness.sources.limits shouldBe listOf(10, 10, 10, 10)
			val preview = viewModel.jumpPreview.value.shouldNotBeNull()
			preview.index shouldBe 30
			preview.id shouldBe jump.id
			preview.cardsIn(30..30, harness.entries).single().item.name shouldBe "D title 0"
			harness.sources.queries.size shouldBe 1
			viewModel.query.value.letter.shouldBeNull()
			viewModel.chips.value.activeLetter.shouldBeNull()
			harness.settings.saves.shouldBeEmpty()

			viewModel.onJumpHandled(jump)
			viewModel.jump.value.shouldBeNull()
			// The grid went there: its covers no longer load ahead
			viewModel.jumpPreview.value.shouldBeNull()

			// Back to a letter already loaded: no page, a new jump even to the same place
			viewModel.jumpToLetter("B")
			runCurrent()
			viewModel.jump.value?.index shouldBe 10
			harness.sources.starts.size shouldBe 4
			harness.close()
		}
	}

	test("# jumps to the start without asking the server") {
		libraryTest {
			val harness = open(Harness(items = titles()))
			harness.viewModel.jumpToLetter("#")
			runCurrent()

			harness.viewModel.jump.value?.index shouldBe 0
			harness.sources.counts.shouldBeEmpty()
			harness.close()
		}
	}

	test("a letter after every title goes to the last one, far jumps load eight pages of items per round in four requests") {
		libraryTest {
			val harness = open(Harness(items = titles() + titles() + titles()))
			harness.viewModel.jumpToLetter("Z")
			runCurrent()

			harness.viewModel.jump.value?.index shouldBe 179
			// Rounds of 8 pages in 4 requests of 20, the last one only up to the end the server counted; the request right
			// before the place of the card goes first in its round
			harness.sources.starts shouldBe listOf(0, 10, 30, 50, 70, 150, 90, 110, 130, 170)
			harness.sources.limits shouldBe listOf(10, 20, 20, 20, 20, 20, 20, 20, 20, 10)
			harness.viewModel.page.value.fullyLoaded shouldBe true
			harness.close()
		}
	}

	test("sorted by name descending the place counts from the end of the alphabet") {
		libraryTest {
			val harness = open(Harness(items = titles().reversed()))
			val viewModel = harness.viewModel
			viewModel.setSort(SortOption(0, ItemSortBy.SORT_NAME, SortOrder.DESCENDING))
			runCurrent()

			viewModel.jumpToLetter("E")
			runCurrent()

			harness.sources.counts shouldBe listOf(LibraryNameRange(startsWithOrGreater = "f"))
			viewModel.jump.value?.index shouldBe 10
			harness.entries[10].item.name shouldBe "E title 9"
			harness.close()
		}
	}

	test("sorted by name descending # goes to the first title with a digit or sign, after every letter") {
		libraryTest {
			val digits = List(5) { BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, name = "${4 - it} title") }
			val harness = open(Harness(items = titles().reversed() + digits))
			val viewModel = harness.viewModel
			viewModel.setSort(SortOption(0, ItemSortBy.SORT_NAME, SortOrder.DESCENDING))
			runCurrent()

			viewModel.jumpToLetter("#")
			runCurrent()

			harness.sources.counts shouldBe listOf(LibraryNameRange(startsWithOrGreater = "a"))
			viewModel.jump.value?.index shouldBe 60
			harness.entries[60].item.name shouldBe "4 title"
			harness.close()
		}
	}

	test("sorted by another field the letter bar does nothing") {
		libraryTest {
			val harness = open(Harness(LibrarySettings(sortBy = ItemSortBy.DATE_CREATED), items = titles()))
			harness.viewModel.jumpToLetter("C")
			runCurrent()

			harness.viewModel.jump.value.shouldBeNull()
			harness.sources.counts.shouldBeEmpty()
			harness.close()
		}
	}

	test("a new query drops a jump on its way, a failed count leaves the grid where it is") {
		libraryTest {
			val harness = open(Harness(items = titles()))
			val viewModel = harness.viewModel

			viewModel.jumpToLetter("E")
			viewModel.toggleFavorites()
			runCurrent()
			viewModel.jump.value.shouldBeNull()

			viewModel.jumpPreview.value.shouldBeNull()

			harness.sources.countFails = true
			viewModel.jumpToLetter("E")
			runCurrent()
			viewModel.jump.value.shouldBeNull()
			viewModel.jumpPreview.value.shouldBeNull()
			viewModel.page.value.error.shouldBeNull()
			harness.close()
		}
	}

	test("a failed page on the way to the letter shows the error and does not jump") {
		libraryTest {
			val harness = Harness(items = titles())
			harness.sources.pageDelay = 100
			open(harness)
			advanceUntilIdle()
			// The page with the title comes, the one before it fails later
			harness.sources.pageDelays[40] = 50
			harness.sources.failing += 10
			harness.viewModel.jumpToLetter("E")
			advanceTimeBy(60)
			harness.viewModel.jumpPreview.value.shouldNotBeNull().cardsIn(40..40, harness.entries).size shouldBe 1
			advanceUntilIdle()

			harness.viewModel.jump.value.shouldBeNull()
			harness.viewModel.page.value.error.shouldNotBeNull()
			// No covers keep loading for a place the grid does not go to
			harness.viewModel.jumpPreview.value.shouldBeNull()
			// None of the pages on the way goes in, the grid stays as it was
			harness.entries.size shouldBe 10
			harness.viewModel.retry()
			advanceUntilIdle()
			harness.entries.size shouldBe 20
			harness.close()
		}
	}

	test("a new pick drops the jump on its way, its pages stay and the new one goes to its title") {
		libraryTest {
			val harness = Harness(items = titles())
			harness.sources.pageDelay = 100
			val viewModel = open(harness).viewModel
			advanceUntilIdle()
			// The page with the B titles comes before the others of the round
			harness.sources.pageDelays[10] = 80

			viewModel.jumpToLetter("E")
			advanceTimeBy(50)
			viewModel.jumpToLetter("B")
			advanceTimeBy(40)

			// The new pick only waits for the pages of the old one, it still gets their cards for its covers
			harness.entries.size shouldBe 10
			val waiting = viewModel.jumpPreview.value.shouldNotBeNull()
			waiting.index shouldBe 10
			waiting.cardsIn(10..10, harness.entries).single().item.name shouldBe "B title 0"

			advanceUntilIdle()
			val jump = viewModel.jump.value.shouldNotBeNull()
			jump.letter shouldBe "B"
			jump.index shouldBe 10
			// Only the latest jump shows its cards
			viewModel.jumpPreview.value.shouldNotBeNull().id shouldBe jump.id
			harness.entries.size shouldBe 50
			harness.close()
		}
	}

	test("a jump to the far end is there after one wave of parallel requests, not one page after the other") {
		libraryTest {
			val harness = Harness(items = titles())
			harness.sources.pageDelay = 100
			val viewModel = open(harness).viewModel
			advanceUntilIdle()
			val start = currentTime

			viewModel.jumpToLetter("F")
			advanceUntilIdle()

			viewModel.jump.value?.index shouldBe 50
			// Five pages of items in four requests that all go out at once: 100 ms instead of 500, and no second wave
			(currentTime - start) shouldBe 100
			harness.sources.starts shouldBe listOf(0, 49, 36, 10, 23)
			harness.sources.limits shouldBe listOf(10, 13, 13, 13, 13)
			harness.close()
		}
	}

	test("the letter index is made once after the first page and replaces the count: a jump asks the server for nothing") {
		libraryTest {
			val harness = Harness(items = titles())
			harness.sources.names = true
			harness.sources.namesDelay = 100
			harness.sources.pageDelay = 100
			val viewModel = open(harness).viewModel
			// Not before the first page, and only after the covers of the first screen had their head start
			advanceTimeBy(100 + LETTER_INDEX_DELAY_MS - 10)
			harness.sources.nameRequests shouldBe 0
			advanceUntilIdle()
			harness.sources.nameRequests shouldBe 1
			val start = currentTime

			viewModel.jumpToLetter("D")
			advanceUntilIdle()

			harness.sources.counts.shouldBeEmpty()
			val jump = viewModel.jump.value.shouldNotBeNull()
			jump.index shouldBe 30
			harness.entries[30].item.name shouldBe "D title 0"
			// One wave of pages, no count before it
			(currentTime - start) shouldBe 100

			viewModel.onJumpHandled(jump)
			viewModel.jumpToLetter("F")
			advanceUntilIdle()
			viewModel.jump.value?.index shouldBe 50
			harness.sources.counts.shouldBeEmpty()
			harness.sources.nameRequests shouldBe 1
			harness.close()
		}
	}

	test("the letter index is built off the main thread, where the cards are built") {
		libraryTest {
			val work = CountingDispatcher(StandardTestDispatcher(testScheduler))
			val harness = Harness(items = titles(), workContext = work)
			harness.sources.names = true
			val viewModel = open(harness).viewModel
			advanceTimeBy(LETTER_INDEX_DELAY_MS - 10)
			viewModel.page.value.entries.size shouldBe 10
			val beforeIndex = work.dispatches
			harness.sources.nameRequests shouldBe 0

			advanceUntilIdle()
			harness.sources.nameRequests shouldBe 1
			// No page came meanwhile: the only work is the index
			viewModel.page.value.entries.size shouldBe 10
			(work.dispatches > beforeIndex) shouldBe true
			harness.close()
		}
	}

	test("while the letter index still loads a count races it and the first answer wins") {
		libraryTest {
			val harness = Harness(items = titles())
			harness.sources.names = true
			harness.sources.namesDelay = 1_000
			harness.sources.countDelay = 50
			val viewModel = open(harness).viewModel
			advanceTimeBy(LETTER_INDEX_DELAY_MS + 100)

			// The count is faster
			viewModel.jumpToLetter("C")
			advanceTimeBy(60)
			viewModel.jump.value?.index shouldBe 20
			harness.sources.counts shouldBe listOf(LibraryNameRange(lessThan = "c"))

			// The index comes before the count: the count is dropped
			harness.sources.countDelay = 2_000
			viewModel.jumpToLetter("E")
			advanceTimeBy(1_000)
			viewModel.jump.value?.index shouldBe 40
			harness.sources.counts.size shouldBe 2
			harness.sources.nameRequests shouldBe 1
			harness.close()
		}
	}

	test("without a letter index (it failed, or another sorting) the server counts as before") {
		libraryTest {
			val harness = Harness(items = titles())
			harness.sources.names = true
			harness.sources.namesFail = true
			val viewModel = open(harness).viewModel
			advanceUntilIdle()

			viewModel.jumpToLetter("B")
			advanceUntilIdle()
			viewModel.jump.value?.index shouldBe 10
			harness.sources.counts shouldBe listOf(LibraryNameRange(lessThan = "b"))

			val other = Harness(LibrarySettings(sortBy = ItemSortBy.DATE_CREATED), items = titles())
			other.sources.names = true
			open(other)
			advanceUntilIdle()
			other.sources.nameRequests shouldBe 0
			harness.close()
			other.close()
		}
	}

	test("a new query drops the letter index on its way and makes its own, descending and with #") {
		libraryTest {
			val digits = List(5) { BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, name = "$it title") }
			val harness = Harness(items = digits + titles())
			harness.sources.names = true
			harness.sources.namesDelay = 1_000
			val viewModel = open(harness).viewModel
			advanceTimeBy(LETTER_INDEX_DELAY_MS + 100)
			harness.sources.nameRequests shouldBe 1

			// The server sorts the other way now
			harness.sources.items = titles().reversed() + digits.reversed()
			viewModel.setSort(SortOption(0, ItemSortBy.SORT_NAME, SortOrder.DESCENDING))
			advanceUntilIdle()
			harness.sources.nameRequests shouldBe 2

			viewModel.jumpToLetter("E")
			advanceUntilIdle()
			viewModel.jump.value?.index shouldBe 10
			harness.entries[10].item.name shouldBe "E title 9"

			viewModel.jumpToLetter("#")
			advanceUntilIdle()
			viewModel.jump.value?.index shouldBe 60
			harness.entries[60].item.name shouldBe "4 title"
			harness.sources.counts.shouldBeEmpty()
			harness.close()
		}
	}

	test("a first page that failed gets its letter index once it comes after all") {
		libraryTest {
			val harness = Harness(items = titles())
			harness.sources.names = true
			harness.sources.failing += 0
			val viewModel = open(harness).viewModel
			advanceUntilIdle()
			viewModel.page.value.error.shouldNotBeNull()
			harness.sources.nameRequests shouldBe 0

			viewModel.retry()
			advanceUntilIdle()
			harness.sources.nameRequests shouldBe 1

			viewModel.jumpToLetter("D")
			advanceUntilIdle()
			viewModel.jump.value?.index shouldBe 30
			harness.sources.counts.shouldBeEmpty()
			harness.close()
		}
	}

	test("a library that fits on the first page makes the letter index from its cards, a huge one keeps counting") {
		libraryTest {
			val harness = Harness(items = titles(), pageSize = 100)
			harness.sources.names = true
			val viewModel = open(harness).viewModel
			advanceUntilIdle()

			viewModel.jumpToLetter("C")
			runCurrent()
			viewModel.jump.value?.index shouldBe 20
			harness.sources.nameRequests shouldBe 0
			harness.sources.counts.shouldBeEmpty()

			val many = List(LibraryLetterIndex.MAX_TITLES + 1) { movie() }
			val huge = Harness(items = many)
			huge.sources.names = true
			open(huge)
			advanceUntilIdle()
			huge.sources.nameRequests shouldBe 0
			harness.close()
			huge.close()
		}
	}

	test("when the pages no longer match the letter index the jump goes to the letter and the index is made anew") {
		libraryTest {
			val harness = Harness(items = titles())
			harness.sources.names = true
			val viewModel = open(harness).viewModel
			advanceUntilIdle()

			// Two C titles came on the server after the index was made
			val added = List(2) { BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, name = "C title new $it") }
			val before = harness.items
			harness.sources.items = before.take(30) + added + before.drop(30)
			viewModel.jumpToLetter("D")
			advanceUntilIdle()

			val jump = viewModel.jump.value.shouldNotBeNull()
			jump.index shouldBe 32
			harness.entries[32].item.name shouldBe "D title 0"
			harness.sources.counts.shouldBeEmpty()
			harness.sources.nameRequests shouldBe 2

			// The new index knows the added titles
			viewModel.onJumpHandled(jump)
			viewModel.jumpToLetter("E")
			advanceUntilIdle()
			viewModel.jump.value?.index shouldBe 42
			harness.entries[42].item.name shouldBe "E title 0"
			harness.close()
		}
	}

	test("when more titles came before the letter than the window reaches past it the server counts the place") {
		libraryTest {
			val harness = Harness(items = titles())
			harness.sources.names = true
			val viewModel = open(harness).viewModel
			advanceUntilIdle()

			// Eight B titles came after the index was made: every loaded title up to the end of the window is before D
			val added = List(8) { BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, name = "B title new $it") }
			val before = harness.items
			harness.sources.items = before.take(20) + added + before.drop(20)
			viewModel.jumpToLetter("D") { index, _ -> index - 5 until index + 5 }
			advanceUntilIdle()

			val jump = viewModel.jump.value.shouldNotBeNull()
			jump.index shouldBe 38
			harness.entries[38].item.name shouldBe "D title 0"
			harness.sources.counts shouldBe listOf(LibraryNameRange(lessThan = "d"))
			harness.sources.nameRequests shouldBe 2

			// The new index knows the added titles, no count any more
			viewModel.onJumpHandled(jump)
			viewModel.jumpToLetter("F") { index, _ -> index - 5 until index + 5 }
			advanceUntilIdle()
			viewModel.jump.value?.index shouldBe 58
			harness.entries[58].item.name shouldBe "F title 0"
			harness.sources.counts.size shouldBe 1
			harness.close()
		}
	}

	test("when the server orders a name its own way the jumps keep correcting, the letter index is made anew once only") {
		libraryTest {
			// The server sorts Ä with the A titles, the index by code point after every letter
			val umlaut = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, name = "Ä title")
			val all = titles()
			val harness = Harness(items = all.take(10) + umlaut + all.drop(10))
			harness.sources.names = true
			val viewModel = open(harness).viewModel
			advanceUntilIdle()
			harness.sources.nameRequests shouldBe 1

			repeat(3) {
				viewModel.jumpToLetter("C")
				advanceUntilIdle()
				val jump = viewModel.jump.value.shouldNotBeNull()
				jump.index shouldBe 21
				harness.entries[21].item.name shouldBe "C title 0"
				viewModel.onJumpHandled(jump)
			}
			harness.sources.nameRequests shouldBe 2
			harness.sources.counts.shouldBeEmpty()
			harness.close()
		}
	}

	test("a jump with the grid's window asks for the cards around the title first and for nothing after them") {
		libraryTest {
			val harness = Harness(items = titles())
			harness.sources.names = true
			val viewModel = open(harness).viewModel
			advanceUntilIdle()
			val totals = mutableListOf<Int>()

			viewModel.jumpToLetter("E") { index, total ->
				totals += total
				index - 5 until index + 5
			}
			advanceUntilIdle()

			viewModel.jump.value?.index shouldBe 40
			totals shouldBe listOf(60)
			harness.sources.starts shouldBe listOf(0, 35, 10)
			harness.sources.limits shouldBe listOf(10, 10, 25)
			harness.entries.size shouldBe 45
			harness.entries[40].item.name shouldBe "E title 0"
			harness.close()
		}
	}

	test("a second jump right after the first does not wait for the next page the step onto the first one started") {
		libraryTest {
			val harness = Harness(items = titles())
			harness.sources.names = true
			harness.sources.pageDelay = 100
			val viewModel = open(harness).viewModel
			advanceUntilIdle()
			val window = { index: Int, _: Int -> index - 5 until index + 5 }

			viewModel.jumpToLetter("D", window = window)
			advanceUntilIdle()
			val first = viewModel.jump.value.shouldNotBeNull()
			first.index shouldBe 30
			harness.entries.size shouldBe 35
			// Landing on the target near the end of the loaded cards starts the next page, a slow one
			harness.sources.pageDelay = 1_000
			viewModel.onJumpHandled(first)
			viewModel.onFocused(first.index)
			runCurrent()
			viewModel.page.value.loading shouldBe true
			harness.sources.pageDelay = 100

			viewModel.jumpToLetter("F", window = window)
			advanceTimeBy(110)

			viewModel.jump.value?.index shouldBe 50
			harness.entries[50].item.name shouldBe "F title 0"
			harness.close()
		}
	}

	test("the place of a letter: below it ascending, from the next letter on descending, # at the start or after the letters") {
		libraryLetterRange("M", SortOrder.ASCENDING) shouldBe LibraryNameRange(lessThan = "m")
		libraryLetterRange("M", SortOrder.DESCENDING) shouldBe LibraryNameRange(startsWithOrGreater = "n")
		libraryLetterRange("Z", SortOrder.DESCENDING) shouldBe LibraryNameRange(startsWithOrGreater = "{")
		libraryLetterRange("Ä", SortOrder.ASCENDING) shouldBe LibraryNameRange(lessThan = "ä")
		libraryLetterRange("#", SortOrder.ASCENDING).shouldBeNull()
		// Descending digits and signs come after the lowest letter of the bar, whichever alphabet it shows
		libraryLetterRange("#", SortOrder.DESCENDING) shouldBe LibraryNameRange(startsWithOrGreater = "a")
		libraryLetterRange("#", SortOrder.DESCENDING, "A B C") shouldBe LibraryNameRange(startsWithOrGreater = "a")
		libraryLetterRange("#", SortOrder.DESCENDING, "АБВABC") shouldBe LibraryNameRange(startsWithOrGreater = "a")
		libraryLetterRange("#", SortOrder.DESCENDING, "אבג") shouldBe LibraryNameRange(startsWithOrGreater = "א")
	}

	test("artist grids have no unwatched filter and keep the stored one when saving") {
		libraryTest {
			val harness = open(Harness(LibrarySettings(unwatched = true), kind = LibraryQueryKind.ARTISTS))
			val viewModel = harness.viewModel

			viewModel.query.value.unwatched shouldBe false
			viewModel.chips.value.unwatched.shouldBeNull()
			viewModel.toggleUnwatched()
			harness.settings.saves.shouldBeEmpty()

			viewModel.toggleFavorites()
			harness.settings.saves.single().unwatched shouldBe true
			harness.settings.saves.single().favorites shouldBe true
			harness.close()
		}
	}

	test("the selection names the card at once and settles after 250 ms, also when the same card comes back") {
		libraryTest {
			val harness = open()
			val viewModel = harness.viewModel

			viewModel.onFocused(2)
			viewModel.selection.value.index shouldBe 2
			viewModel.selection.value.settled shouldBe false
			viewModel.selection.value.entry shouldBeSameInstanceAs harness.entries[2]

			advanceTimeBy(249)
			viewModel.selection.value.settled shouldBe false
			advanceTimeBy(2)
			viewModel.selection.value.settled shouldBe true
			viewModel.selection.value.entry shouldBeSameInstanceAs harness.entries[2]

			// The same card gets the focus again (from the chips or the menu): it rests anew
			viewModel.onFocused(2)
			viewModel.selection.value.settled shouldBe false
			advanceTimeBy(251)
			viewModel.selection.value.settled shouldBe true
			harness.close()
		}
	}

	test("moving on restarts the rest, only the card the selection stops on settles") {
		libraryTest {
			val harness = open()
			val viewModel = harness.viewModel

			viewModel.onFocused(0)
			advanceTimeBy(200)
			viewModel.onFocused(1)
			advanceTimeBy(200)
			viewModel.selection.value.settled shouldBe false
			advanceTimeBy(51)
			viewModel.selection.value.settled shouldBe true
			viewModel.selection.value.index shouldBe 1
			viewModel.focusedKey shouldBe harness.entries[1].model.key
			harness.close()
		}
	}

	test("a new query clears the selection") {
		libraryTest {
			val harness = open()
			val viewModel = harness.viewModel
			viewModel.onFocused(3)
			advanceTimeBy(300)

			viewModel.toggleFavorites()
			viewModel.focusedIndex.value shouldBe -1
			viewModel.focusedKey.shouldBeNull()
			advanceTimeBy(300)
			viewModel.selection.value.index shouldBe -1
			viewModel.selection.value.entry.shouldBeNull()
			harness.close()
		}
	}

	test("a failed next page loads again on the next step") {
		libraryTest {
			val harness = open()
			val viewModel = harness.viewModel
			harness.sources.failing += 10

			viewModel.onFocused(6)
			advanceUntilIdle()
			viewModel.page.value.error.shouldNotBeNull()
			harness.entries.size shouldBe 10

			viewModel.onFocused(7)
			advanceUntilIdle()
			viewModel.page.value.error.shouldBeNull()
			harness.entries.size shouldBe 20
			harness.close()
		}
	}

	test("a failed next page loads again on a step at the end, where the focus can not move on") {
		libraryTest {
			val harness = open(Harness(items = List(15) { movie() }))
			val viewModel = harness.viewModel
			harness.sources.failing += 10

			// The focus reached the last loaded card while the next page failed
			viewModel.onFocused(9)
			advanceUntilIdle()
			viewModel.page.value.error.shouldNotBeNull()
			viewModel.page.value.loading shouldBe false

			// Down again at the end: the card stays the same, the step loads the page anew
			viewModel.loadMoreAtEnd() shouldBe true
			viewModel.page.value.loading shouldBe true
			viewModel.page.value.error.shouldBeNull()
			viewModel.loadMoreAtEnd() shouldBe true
			advanceUntilIdle()
			harness.entries.size shouldBe 15
			harness.sources.starts shouldBe listOf(0, 10, 10)
			viewModel.focusedIndex.value shouldBe 9

			// Everything is there: nothing more is coming
			viewModel.loadMoreAtEnd() shouldBe false
			harness.sources.starts.size shouldBe 3
			harness.close()
		}
	}

	test("a card leaving before the focused one moves the focused index with its card") {
		libraryTest {
			val items = List(10) { movie(favorite = true) }
			val harness = open(Harness(LibrarySettings(favorites = true), items = items))
			val viewModel = harness.viewModel
			viewModel.onFocused(5)
			val key = viewModel.focusedKey

			harness.loader.results[items[2].id] = { items[2].copy(userData = userData(favorite = false)) }
			viewModel.onItemChanged(items[2].id)
			runCurrent()

			harness.entries.size shouldBe 9
			viewModel.page.value.total shouldBe 9
			viewModel.focusedIndex.value shouldBe 4
			viewModel.focusedKey shouldBe key
			harness.close()
		}
	}

	test("when the focused card leaves the grid the card at its place takes over") {
		libraryTest {
			val items = List(10) { movie(played = false) }
			val harness = open(Harness(LibrarySettings(unwatched = true), items = items))
			val viewModel = harness.viewModel
			viewModel.onFocused(3)
			advanceTimeBy(300)

			harness.loader.results[items[3].id] = { items[3].copy(userData = userData(played = true)) }
			viewModel.onItemChanged(items[3].id)
			runCurrent()

			viewModel.focusedIndex.value shouldBe 3
			viewModel.focusedKey shouldBe items[4].id.toString()
			viewModel.selection.value.settled shouldBe false
			advanceTimeBy(251)
			viewModel.selection.value.entry?.item shouldBe items[4]
			harness.close()
		}
	}

	test("a title watched on another device is loaded again wherever it stands, only while the library is shown") {
		libraryTest {
			val harness = open()
			val item = harness.items[7]
			val changed = item.copy(name = "watched")
			harness.loader.results[item.id] = { changed }
			harness.signals.changed.value = setOf(item.id)
			advanceTimeBy(5_000)
			harness.loader.loads.shouldBeEmpty()

			harness.viewModel.onResumed(firstTime = false)
			advanceTimeBy(5_000)
			harness.entries[7].item shouldBeSameInstanceAs changed

			harness.viewModel.onPaused()
			harness.close()
		}
	}

	test("a changed title is asked for again as long as the server does not answer") {
		libraryTest {
			val harness = open()
			val item = harness.items[7]
			val changed = item.copy(name = "watched")
			var offline = true
			harness.loader.results[item.id] = { if (offline) throw InvalidStatusException(503) else changed }
			harness.signals.changed.value = setOf(item.id)
			harness.viewModel.onResumed(firstTime = true)
			advanceTimeBy(1_000)
			harness.loader.loads shouldBe listOf(item.id)
			offline = false
			advanceTimeBy(ROW_RETRY_DELAYS_MS.first())
			harness.entries[7].item shouldBeSameInstanceAs changed
			harness.viewModel.onPaused()
			harness.close()
		}
	}

	test("after a time nobody listened the cards around the focus are asked for again, not only the first page") {
		libraryTest {
			val harness = open()
			val titles = harness.items
			repeat(5) {
				harness.viewModel.onFocused(harness.entries.size - 1)
				advanceTimeBy(1_000)
			}
			harness.entries.size shouldBe 30
			harness.viewModel.onFocused(25)
			advanceTimeBy(1_000)
			val watched = titles[27].copy(name = "watched")
			harness.sources.items = titles.map { if (it.id == watched.id) watched else it }
			harness.signals.changed.value = null
			harness.viewModel.onResumed(firstTime = true)
			advanceTimeBy(1_000)
			harness.entries[27].item shouldBeSameInstanceAs watched
			harness.viewModel.focusedIndex.value shouldBe 25
			harness.viewModel.onPaused()
			harness.close()
		}
	}

	test("the first page is asked for again after a return while the server does not answer") {
		libraryTest {
			val harness = open()
			harness.sources.starts.clear()
			harness.sources.failing += 0
			harness.viewModel.onResumed(firstTime = false)
			advanceTimeBy(RESUME_REFRESH_DELAY_MS + 100)
			harness.sources.starts shouldBe listOf(0)
			advanceTimeBy(ROW_RETRY_DELAYS_MS.first() + 100)
			harness.sources.starts shouldBe listOf(0, 0)
			harness.viewModel.onPaused()
			harness.close()
		}
	}

	test("a changed card that still fits is replaced in place") {
		libraryTest {
			val harness = open()
			val item = harness.items[1]
			val changed = item.copy(name = "new")
			harness.loader.results[item.id] = { changed }

			harness.viewModel.onItemChanged(item.id)
			runCurrent()

			harness.entries[1].item shouldBeSameInstanceAs changed
			harness.entries[1].model.key shouldBe item.id.toString()
			harness.close()
		}
	}

	test("a focused card replaced in place is named by the selection, settled or not") {
		libraryTest {
			val harness = open()
			val viewModel = harness.viewModel
			val item = harness.items[2]
			viewModel.onFocused(2)
			advanceTimeBy(300)
			viewModel.selection.value.settled shouldBe true

			val seen = item.copy(userData = userData(played = true))
			harness.loader.results[item.id] = { seen }
			viewModel.onItemChanged(item.id)
			runCurrent()

			viewModel.focusedIndex.value shouldBe 2
			viewModel.selection.value.index shouldBe 2
			viewModel.selection.value.settled shouldBe true
			viewModel.selection.value.entry?.item shouldBeSameInstanceAs seen

			// Changed while the selection still rests: it names the new entry and settles on time with it
			viewModel.onFocused(3)
			advanceTimeBy(100)
			val other = harness.items[3]
			val favorite = other.copy(userData = userData(favorite = true))
			harness.loader.results[other.id] = { favorite }
			viewModel.onItemChanged(other.id)
			runCurrent()
			viewModel.selection.value.settled shouldBe false
			viewModel.selection.value.entry?.item shouldBeSameInstanceAs favorite
			advanceTimeBy(151)
			viewModel.selection.value.settled shouldBe true
			viewModel.selection.value.entry?.item shouldBeSameInstanceAs favorite
			harness.close()
		}
	}

	test("an item the server no longer has (404) leaves the grid, other errors keep it") {
		libraryTest {
			val harness = open()
			val gone = harness.items[0]
			val broken = harness.items[1]
			harness.loader.results[gone.id] = { throw InvalidStatusException(404) }
			harness.loader.results[broken.id] = { throw InvalidStatusException(500) }

			harness.viewModel.onItemChanged(broken.id)
			harness.viewModel.onItemChanged(gone.id)
			runCurrent()

			harness.entries.none { it.id == gone.id } shouldBe true
			harness.entries.any { it.id == broken.id } shouldBe true
			harness.viewModel.page.value.total shouldBe 29
			harness.close()
		}
	}

	test("items that are not in the grid are not loaded") {
		libraryTest {
			val harness = open()
			harness.viewModel.onItemChanged(UUID.randomUUID())
			runCurrent()
			harness.loader.loads.shouldBeEmpty()
			harness.close()
		}
	}

	test("the first resume does nothing") {
		libraryTest {
			val harness = open()
			harness.signals.deleted = harness.items[0].id
			harness.viewModel.onFocused(0)

			harness.viewModel.onResumed(firstTime = true)
			advanceTimeBy(1000)

			harness.signals.taken shouldBe 0
			harness.loader.loads.shouldBeEmpty()
			harness.entries.size shouldBe 10
			harness.close()
		}
	}

	test("a first page that failed is asked for again by itself while the library is shown") {
		libraryTest {
			val harness = Harness()
			harness.sources.failing += 0
			harness.viewModel.onResumed(firstTime = true)
			val viewModel = open(harness).viewModel
			viewModel.page.value.error.shouldNotBeNull()
			harness.sources.starts shouldBe listOf(0)

			// Fails once more: the next pause is longer
			harness.sources.failing += 0
			advanceTimeBy(FIRST_PAGE_RETRY_DELAYS_MS[0] + 1)
			harness.sources.starts shouldBe listOf(0, 0)
			viewModel.page.value.error.shouldNotBeNull()
			advanceTimeBy(FIRST_PAGE_RETRY_DELAYS_MS[1] - 100)
			harness.sources.starts shouldBe listOf(0, 0)

			advanceTimeBy(200)
			viewModel.page.value.error.shouldBeNull()
			harness.entries.size shouldBe 10
			// The cards are there: nothing asks again
			advanceUntilIdle()
			harness.sources.starts shouldBe listOf(0, 0, 0)
			harness.close()
		}
	}

	test("a first page that failed waits while the library is hidden, a new query drops the retry") {
		libraryTest {
			val harness = Harness()
			harness.sources.failing += 0
			harness.viewModel.onResumed(firstTime = true)
			val viewModel = open(harness).viewModel
			viewModel.onPaused()
			advanceUntilIdle()
			harness.sources.starts shouldBe listOf(0)

			viewModel.toggleFavorites()
			viewModel.onResumed(firstTime = true)
			advanceUntilIdle()
			// Only the new query, whose first page came
			harness.sources.starts shouldBe listOf(0, 0)
			viewModel.page.value.error.shouldBeNull()
			harness.close()
		}
	}

	test("coming back loads a first page that failed again") {
		libraryTest {
			val harness = Harness()
			harness.sources.failing += 0
			open(harness)
			harness.entries.shouldBeEmpty()

			harness.viewModel.onPaused()
			harness.viewModel.onResumed(firstTime = false)
			advanceTimeBy(501)
			runCurrent()

			harness.sources.starts shouldBe listOf(0, 0)
			harness.entries.size shouldBe 10
			harness.viewModel.page.value.error.shouldBeNull()
			harness.close()
		}
	}

	test("coming back removes a deleted card at once and loads the first page again after 500 ms") {
		libraryTest {
			val harness = open()
			val viewModel = harness.viewModel
			val deleted = harness.items[1]
			viewModel.onFocused(4)
			viewModel.onPaused()

			harness.signals.deleted = deleted.id
			harness.sources.items -= deleted
			viewModel.onResumed(firstTime = false)

			harness.entries.none { it.id == deleted.id } shouldBe true
			harness.signals.deleted.shouldBeNull()
			viewModel.focusedIndex.value shouldBe 3
			advanceTimeBy(499)
			harness.sources.starts shouldBe listOf(0)
			advanceTimeBy(2)
			runCurrent()
			harness.sources.starts shouldBe listOf(0, 0)
			// The focused card came with the first page, it is not loaded on its own
			harness.loader.loads.shouldBeEmpty()
			viewModel.focusedIndex.value shouldBe 3
			harness.close()
		}
	}

	test("coming back, cards of the first page changed elsewhere update or leave the filtered grid, later pages stay") {
		libraryTest {
			val items = List(30) { movie(played = false) }
			val harness = open(Harness(LibrarySettings(unwatched = true), items = items))
			val viewModel = harness.viewModel
			viewModel.onFocused(3)
			viewModel.onFocused(6)
			advanceUntilIdle()
			viewModel.onFocused(3)
			advanceTimeBy(300)
			harness.entries.size shouldBe 20
			val untouched = harness.entries[0]
			val later = harness.entries.drop(10).map { it.model.key }
			viewModel.onPaused()

			// Elsewhere: card 5 was watched (it leaves the unwatched grid), card 2 got a favorite, a new title came in first
			val added = movie()
			val favorite = items[2].copy(userData = userData(favorite = true))
			harness.sources.items = listOf(added) + items.take(2) + favorite + items.slice(3..4) + items.drop(6)
			viewModel.onResumed(firstTime = false)
			advanceTimeBy(501)
			runCurrent()

			harness.entries.first().item shouldBe added
			harness.entries.none { it.id == items[5].id } shouldBe true
			harness.entries[3].item shouldBeSameInstanceAs favorite
			harness.entries[3].model.key shouldBe items[2].id.toString()
			harness.entries[1] shouldBeSameInstanceAs untouched
			// Later pages stay as they are
			harness.entries.drop(10).map { it.model.key } shouldBe later
			harness.entries.map { it.id }.toSet().size shouldBe harness.entries.size
			viewModel.page.value.total shouldBe 30
			// The focus follows its card, the selection names the card as it is now
			viewModel.focusedIndex.value shouldBe 4
			viewModel.focusedKey shouldBe items[3].id.toString()
			viewModel.selection.value.entry shouldBeSameInstanceAs harness.entries[4]
			harness.loader.loads.shouldBeEmpty()
			harness.close()
		}
	}

	test("coming back, a focused card the first page no longer holds gives the focus to the card at its place") {
		libraryTest {
			val items = List(10) { movie(favorite = true) }
			val harness = open(Harness(LibrarySettings(favorites = true), items = items))
			val viewModel = harness.viewModel
			viewModel.onFocused(4)
			viewModel.onPaused()

			harness.sources.items = items - items[4]
			viewModel.onResumed(firstTime = false)
			advanceTimeBy(501)
			runCurrent()

			harness.entries.size shouldBe 9
			viewModel.page.value.total shouldBe 9
			viewModel.focusedIndex.value shouldBe 4
			viewModel.focusedKey shouldBe items[5].id.toString()
			harness.loader.loads.shouldBeEmpty()
			harness.close()
		}
	}

	test("coming back, a focused card beyond the first page is loaded again on its own") {
		libraryTest {
			val harness = open()
			val viewModel = harness.viewModel
			viewModel.onFocused(7)
			advanceUntilIdle()
			viewModel.onFocused(12)
			val focused = harness.items[12]
			harness.loader.results[focused.id] = { focused }
			viewModel.onPaused()

			viewModel.onResumed(firstTime = false)
			advanceTimeBy(501)
			runCurrent()

			harness.sources.starts shouldBe listOf(0, 10, 0)
			harness.loader.loads shouldBe listOf(focused.id)
			harness.close()
		}
	}

	test("coming back, a first page that fails to load keeps the grid as it is, without an error") {
		libraryTest {
			val harness = open()
			val viewModel = harness.viewModel
			viewModel.onFocused(2)
			val before = harness.entries.map { it.model.key }
			harness.sources.failing += 0
			harness.loader.results[harness.items[2].id] = { harness.items[2] }

			viewModel.onResumed(firstTime = false)
			advanceTimeBy(501)
			runCurrent()

			harness.entries.map { it.model.key } shouldBe before
			viewModel.page.value.error.shouldBeNull()
			// Without the first page the focused card is still loaded again
			harness.loader.loads shouldBe listOf(harness.items[2].id)
			harness.close()
		}
	}

	test("a deleted item that is not in this grid stays for the other screens") {
		libraryTest {
			val harness = open()
			val other = UUID.randomUUID()
			harness.signals.deleted = other

			harness.viewModel.onResumed(firstTime = false)

			harness.signals.taken shouldBe 0
			harness.signals.deleted shouldBe other
			harness.close()
		}
	}

	test("leaving again before the 500 ms are over loads nothing") {
		libraryTest {
			val harness = open()
			harness.viewModel.onFocused(0)
			harness.viewModel.onResumed(firstTime = false)
			advanceTimeBy(300)
			harness.viewModel.onPaused()
			advanceTimeBy(1000)

			harness.loader.loads.shouldBeEmpty()
			harness.sources.starts shouldBe listOf(0)
			harness.close()
		}
	}

	test("a new layout builds the cards again without a new query, focus stays") {
		libraryTest {
			val harness = open()
			val viewModel = harness.viewModel
			viewModel.onFocused(3)
			val keys = harness.entries.map { it.model.key }

			viewModel.updateLayout(entries("v2"))
			runCurrent()

			harness.sources.queries.size shouldBe 1
			harness.sources.starts shouldBe listOf(0)
			harness.entries.map { it.model.key } shouldBe keys
			harness.entries.map { it.model.title }.toSet() shouldBe setOf("v2")
			viewModel.focusedIndex.value shouldBe 3
			harness.close()
		}
	}

	test("without a card factory the grid waits for the first layout") {
		libraryTest {
			val harness = open(Harness(factory = null))
			harness.viewModel.settings.value.shouldNotBeNull()
			harness.sources.queries.shouldBeEmpty()

			harness.viewModel.updateLayout(entries("v1"))
			runCurrent()
			harness.sources.queries.size shouldBe 1
			harness.entries.size shouldBe 10
			harness.close()
		}
	}

	test("a click launches with the loaded cards, the query type and the sort order of the grid") {
		libraryTest {
			val harness = open(Harness(LibrarySettings(sortBy = ItemSortBy.DATE_CREATED, sortOrder = SortOrder.DESCENDING)))

			val context = harness.viewModel.launchContext(2).shouldNotBeNull()
			context.index shouldBe 2
			context.items.size shouldBe 10
			context.items[2] shouldBeSameInstanceAs harness.entries[2].row
			context.queryType shouldBe QueryType.Items
			context.sortBy shouldBe ItemSortBy.DATE_CREATED
			context.sortOrder shouldBe SortOrder.DESCENDING
			harness.viewModel.launchContext(10).shouldBeNull()
			harness.close()
		}
	}

	test("artist grids launch with their own query type") {
		libraryTest {
			val harness = open(Harness(kind = LibraryQueryKind.ALBUM_ARTISTS))
			harness.viewModel.launchContext(0)?.queryType shouldBe QueryType.AlbumArtists
			harness.close()
		}
	}

	test("the focus follows its card by key, else stays at its place within the grid") {
		fun focusAfter(keys: List<String>, key: String?, index: Int) = libraryFocusAfterChange(keys.anchorKeys { it }, key, index)
		focusAfter(listOf("a", "b", "c"), "c", 3) shouldBe 2
		focusAfter(listOf("a", "b", "c"), "x", 1) shouldBe 1
		focusAfter(listOf("a", "b"), "x", 2) shouldBe 1
		focusAfter(emptyList(), "x", 0) shouldBe -1
		focusAfter(listOf("a"), null, -1) shouldBe -1
	}

	test("the focus searches its card from its place, without reading every key of a big grid") {
		val keys = List(3_000) { "k$it" }
		var read = 0
		val counted = object : AnchorKeys {
			override val size = keys.size
			override fun keyAt(index: Int): Any = keys[index].also { read++ }
		}
		// A card before it left: the focused card moved up by one
		libraryFocusAfterChange(counted, "k1500", 1501) shouldBe 1500
		read shouldBe 3
		libraryFocusAfterChange(counted, "gone", 2_999) shouldBe 2_999
	}

	test("the header asks for the media details of a title once the focus rested on it, moving on quickly asks for none") {
		libraryTest {
			val harness = open(Harness(items = videos(30)))
			val vm = harness.viewModel

			vm.onFocused(0)
			advanceTimeBy(MEDIA_DETAILS_DELAY_MS - 50)
			vm.onFocused(1)
			advanceTimeBy(MEDIA_DETAILS_DELAY_MS - 50)
			vm.onFocused(2)
			runCurrent()
			harness.details.loads.shouldBeEmpty()

			advanceTimeBy(MEDIA_DETAILS_DELAY_MS + 1)
			harness.details.loads shouldBe listOf(harness.items[2].id)
			val details = vm.mediaDetails.value.shouldNotBeNull()
			details.itemId shouldBe harness.items[2].id
			details.source shouldBeSameInstanceAs harness.details.sources.getValue(harness.items[2].id)
			// The same card again (back from the chips) asks for nothing more
			vm.onFocused(2)
			advanceUntilIdle()
			harness.details.loads.size shouldBe 1
			harness.close()
		}
	}

	test("media details asked for once come at once the next time, from a small cache") {
		libraryTest {
			val harness = open(Harness(items = videos(30)))
			val vm = harness.viewModel
			vm.onFocused(1)
			advanceUntilIdle()
			vm.onFocused(2)
			advanceUntilIdle()

			vm.onFocused(1)
			runCurrent()
			vm.mediaDetails.value?.itemId shouldBe harness.items[1].id
			advanceUntilIdle()
			harness.details.loads shouldBe listOf(harness.items[1].id, harness.items[2].id)
			harness.close()
		}
	}

	test("moving on cancels the request on its way, its late answer never shows") {
		libraryTest {
			val harness = open(Harness(items = videos(30)))
			harness.details.delayMs = 1_000
			val vm = harness.viewModel

			vm.onFocused(1)
			advanceTimeBy(MEDIA_DETAILS_DELAY_MS + 500)
			harness.details.loads shouldBe listOf(harness.items[1].id)
			vm.onFocused(2)
			runCurrent()
			harness.details.cancelled shouldBe listOf(harness.items[1].id)

			advanceUntilIdle()
			harness.details.loads shouldBe listOf(harness.items[1].id, harness.items[2].id)
			vm.mediaDetails.value?.itemId shouldBe harness.items[2].id
			// The cancelled one was not kept: going back asks again
			vm.onFocused(1)
			advanceUntilIdle()
			harness.details.loads.size shouldBe 3
			harness.close()
		}
	}

	test("folders, series and albums ask for no media details, a failure shows none and asks again next time") {
		libraryTest {
			val items = listOf(
				BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.SERIES, isFolder = true, mediaType = MediaType.UNKNOWN),
				BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MUSIC_ALBUM, isFolder = true, mediaType = MediaType.UNKNOWN),
			) + videos(10)
			items[0].hasLibraryMediaDetails() shouldBe false
			items[2].hasLibraryMediaDetails() shouldBe true
			val harness = open(Harness(items = items))
			val vm = harness.viewModel
			vm.onFocused(0)
			advanceUntilIdle()
			vm.onFocused(1)
			advanceUntilIdle()
			harness.details.loads.shouldBeEmpty()

			harness.details.fail = true
			vm.onFocused(2)
			advanceUntilIdle()
			vm.mediaDetails.value.shouldBeNull()
			harness.details.fail = false
			vm.onFocused(3)
			advanceUntilIdle()
			vm.onFocused(2)
			advanceUntilIdle()
			harness.details.loads shouldBe listOf(items[2].id, items[3].id, items[2].id)
			vm.mediaDetails.value?.itemId shouldBe items[2].id
			harness.close()
		}
	}

	test("a library loads whole in the background once its first page and letter index are there, then a jump only scrolls") {
		libraryTest {
			val harness = Harness(items = titles(), backgroundLimit = 3_000)
			harness.sources.names = true
			harness.sources.namesDelay = 100
			harness.sources.pageDelay = 100
			val viewModel = open(harness).viewModel
			viewModel.onResumed(firstTime = true)

			// First page at 100 ms, the letter index 500 ms later and 100 ms long: the background waits for both
			advanceTimeBy(100 + LETTER_INDEX_DELAY_MS + 100 - 1)
			harness.sources.starts shouldBe listOf(0)
			advanceUntilIdle()
			harness.sources.nameRequests shouldBe 1
			// The other 50 titles in two requests side by side
			harness.sources.starts shouldBe listOf(0, 10, 35)
			harness.sources.limits shouldBe listOf(10, 25, 25)
			harness.entries.map { it.id } shouldBe harness.items.map { it.id }
			viewModel.page.value.total shouldBe 60

			val start = currentTime
			viewModel.jumpToLetter("D")
			runCurrent()
			viewModel.jump.value?.index shouldBe 30
			currentTime shouldBe start
			harness.sources.starts.size shouldBe 3
			harness.sources.counts.shouldBeEmpty()
			harness.close()
		}
	}

	test("cards loaded in the background and built again for a new layout are built ahead, without their placeholders") {
		libraryTest {
			val cards = CountingEntries()
			val harness = open(Harness(items = titles(), factory = cards, backgroundLimit = 3_000))
			harness.viewModel.onResumed(firstTime = true)
			advanceUntilIdle()

			harness.entries.size shouldBe 60
			cards.shown shouldBe 10
			cards.ahead shouldBe 50

			val rebuilt = CountingEntries()
			harness.viewModel.updateLayout(rebuilt)
			advanceUntilIdle()
			rebuilt.shown shouldBe 0
			rebuilt.ahead shouldBe 60
			harness.close()
		}
	}

	test("the background loading waits while the library is hidden") {
		libraryTest {
			val harness = Harness(items = titles(), backgroundLimit = 3_000)
			val viewModel = open(harness).viewModel
			advanceUntilIdle()
			harness.sources.starts shouldBe listOf(0)

			viewModel.onResumed(firstTime = true)
			advanceUntilIdle()
			harness.entries.size shouldBe 60
			harness.close()
		}
	}

	test("a new query drops the background loading on its way and loads its own after its first page") {
		libraryTest {
			val harness = Harness(items = titles(), backgroundLimit = 3_000)
			harness.sources.pageDelay = 100
			val viewModel = open(harness).viewModel
			viewModel.onResumed(firstTime = true)
			// Without a letter index the background starts 500 ms after the first page
			advanceTimeBy(100 + LETTER_INDEX_DELAY_MS + 50)
			harness.sources.starts shouldBe listOf(0, 10, 35)

			viewModel.toggleFavorites()
			advanceUntilIdle()
			harness.sources.queries.size shouldBe 2
			harness.sources.starts shouldBe listOf(0, 10, 35, 0, 10, 35)
			viewModel.page.value.generation shouldBe 2
			harness.entries.map { it.id } shouldBe harness.items.map { it.id }
			harness.close()
		}
	}

	test("a jump while the background still loads uses its requests: nothing is asked for twice") {
		libraryTest {
			val harness = Harness(items = titles(), backgroundLimit = 3_000)
			harness.sources.names = true
			harness.sources.namesDelay = 100
			harness.sources.pageDelay = 100
			val viewModel = open(harness).viewModel
			viewModel.onResumed(firstTime = true)
			advanceTimeBy(100 + LETTER_INDEX_DELAY_MS + 100 + 50)
			harness.sources.starts shouldBe listOf(0, 10, 35)
			val start = currentTime

			viewModel.jumpToLetter("E") { index, _ -> index - 2..index + 2 }
			advanceUntilIdle()
			viewModel.jump.value?.index shouldBe 40
			// It landed when the background requests came, 50 ms later
			harness.sources.starts shouldBe listOf(0, 10, 35)
			harness.sources.counts.shouldBeEmpty()
			harness.entries.size shouldBe 60
			currentTime - start shouldBe 50
			harness.close()
		}
	}

	test("coming back while the background loads removes a deleted card and merges the first page, the grid stays right") {
		libraryTest {
			val harness = Harness(items = titles(), backgroundLimit = 3_000)
			harness.sources.pageDelay = 100
			val viewModel = open(harness).viewModel
			viewModel.onResumed(firstTime = true)
			advanceTimeBy(100 + LETTER_INDEX_DELAY_MS + 50)
			harness.sources.starts shouldBe listOf(0, 10, 35)

			// Deleted on the details page: the server no longer has it
			val deleted = harness.items[3]
			harness.sources.items = harness.items - deleted
			harness.signals.deleted = deleted.id
			viewModel.onPaused()
			viewModel.onResumed(firstTime = false)
			harness.entries.size shouldBe 9
			advanceUntilIdle()

			harness.entries.map { it.id } shouldBe harness.items.map { it.id }
			viewModel.page.value.total shouldBe 59
			harness.entries.map { it.id }.toSet().size shouldBe 59
			harness.close()
		}
	}

})
