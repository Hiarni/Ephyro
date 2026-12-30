package org.jellyfin.androidtv.ui.tv

import androidx.lifecycle.viewModelScope
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.jellyfin.androidtv.constant.ChangeTriggerType
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.BaseItemPersonBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ChapterItemInfoBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.GridButtonBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.SeriesTimerInfoDtoBaseRowItem
import org.jellyfin.androidtv.ui.tv.browse.BROWSE_ROWS_AHEAD
import org.jellyfin.androidtv.ui.tv.browse.BROWSE_ROW_PATIENCE_MS
import org.jellyfin.androidtv.ui.tv.browse.BrowseButton
import org.jellyfin.androidtv.ui.tv.browse.BrowseCardStyle
import org.jellyfin.androidtv.ui.tv.browse.BrowseContent
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowFactory
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowPage
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowQuery
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowSpec
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowTitle
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowsSource
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowsViewModel
import org.jellyfin.androidtv.ui.tv.card.CardModel
import org.jellyfin.androidtv.ui.tv.rows.ItemRow
import org.jellyfin.androidtv.ui.tv.rows.ROW_RETURN_DELAY_MS
import org.jellyfin.androidtv.ui.tv.rows.RowEntry
import org.jellyfin.androidtv.ui.tv.rows.RowRefreshSignals
import org.jellyfin.androidtv.ui.tv.rows.RowsStatus
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetRecommendedProgramsRequest
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

private fun movie(name: String) = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, name = name)
private fun movies(count: Int) = List(count) { movie("$it") }

private object BrowseCards : BrowseRowFactory {
	override fun title(title: BrowseRowTitle) = (title as BrowseRowTitle.Text).text
	override fun entry(style: BrowseCardStyle, content: BrowseContent, key: String): RowEntry {
		val row = when (content) {
			is BrowseContent.Item -> BaseItemDtoBaseRowItem(content.item)
			is BrowseContent.Timer -> SeriesTimerInfoDtoBaseRowItem(content.timer)
			is BrowseContent.Person -> BaseItemPersonBaseRowItem(content.person)
			is BrowseContent.Chapter -> ChapterItemInfoBaseRowItem(content.chapter)
			is BrowseContent.Button -> GridButtonBaseRowItem(GridButton(content.button.id, content.button.name))
		}
		return RowEntry(row, CardModel(key, row.itemId, null, null, null, null, 0f, 0f, 0))
	}
}

private fun spec(key: String, pageSize: Int = 0, triggers: Set<ChangeTriggerType> = emptySet()) = BrowseRowSpec(
	key = key,
	title = BrowseRowTitle.Text(key),
	query = BrowseRowQuery.Items(GetItemsRequest(searchTerm = key)),
	pageSize = pageSize,
	triggers = triggers,
)

private val buttons = spec("views").copy(query = BrowseRowQuery.Buttons, buttons = listOf(BrowseButton.GRID), keepWithoutItems = true)

private class Request(val row: String, val start: Int, val limit: Int?) {
	override fun toString() = "$row@$start+$limit"
}

@OptIn(ExperimentalCoroutinesApi::class)
class BrowseRowsViewModelTests : FunSpec({
	class Browse(private val scope: TestScope, source: BrowseRowsSource) {
		/** What the server has for each row; a missing row is empty. */
		val server = mutableMapOf<String, List<BaseItemDto>>()

		/** Runs before a row is answered: waits or fails. */
		val before = mutableMapOf<String, suspend () -> Unit>()
		val requests = mutableListOf<Request>()
		val items = mutableMapOf<UUID, () -> BaseItemDto>()
		var deleted: UUID? = null
		val happened = mutableMapOf<ChangeTriggerType, Instant>()
		val scheduler get() = scope.testScheduler
		val now: Instant get() = Instant.ofEpochMilli(scope.testScheduler.currentTime)

		val model = BrowseRowsViewModel(
			source = source,
			loader = { query, start, limit ->
				val key = (query as? BrowseRowQuery.Items)?.request?.searchTerm ?: "programs"
				requests += Request(key, start, limit)
				before[key]?.invoke()
				val all = server[key].orEmpty()
				BrowseRowPage(all.drop(start).take(limit ?: all.size).map { BrowseContent.Item(it) }, all.size)
			},
			signals = object : RowRefreshSignals {
				override fun deletedItemId() = deleted
				override fun deletionHandled() { deleted = null }
				override fun last(trigger: ChangeTriggerType) = happened[trigger]
			},
			itemLoader = { id -> items.getValue(id)() },
			workContext = StandardTestDispatcher(scope.testScheduler),
			now = { now },
		)

		fun start() {
			model.setFactory(BrowseCards)
			model.onResumed()
			settle()
		}

		fun settle(ms: Long = 200) {
			scope.testScheduler.advanceTimeBy(ms)
			scope.testScheduler.runCurrent()
		}

		fun comeBack() {
			model.onPaused()
			settle()
			model.onResumed()
			settle(ROW_RETURN_DELAY_MS + 200)
		}

		fun focus(row: String, index: Int) {
			model.selector.onFocused(row, row(row).entries[index].model.key)
			settle()
		}

		fun shown() = model.column.value.map { it.key }
		fun row(key: String) = model.column.value.first { it.key == key } as ItemRow
		fun names(key: String) = row(key).entries.map { it.row.baseItem?.name ?: (it.row as GridButtonBaseRowItem).gridButton.text }
		fun loaded() = requests.map { it.row }
	}

	fun browse(source: BrowseRowsSource, block: suspend Browse.() -> Unit) = runTest {
		Dispatchers.setMain(StandardTestDispatcher(testScheduler))
		val browse = Browse(this, source)
		try {
			browse.block()
		} finally {
			browse.model.viewModelScope.cancel()
			Dispatchers.resetMain()
		}
	}

	fun rows(vararg specs: BrowseRowSpec) = BrowseRowsSource(specs.toList())

	test("empty rows are left out, their buttons too unless they stand alone") {
		val playlists = spec("playlists").copy(buttons = listOf(BrowseButton.FAVORITE_SONGS), keepWithoutItems = true)
		val timers = spec("timers").copy(buttons = listOf(BrowseButton.RECORDINGS))
		browse(rows(spec("a"), spec("b"), playlists, timers, buttons)) {
			server["b"] = listOf(movie("B"))
			start()
			shown() shouldBe listOf("b", "playlists", "views")
			names("playlists") shouldBe listOf("FAVORITE_SONGS")
			names("views") shouldBe listOf("GRID")
			model.onlyButtons.value shouldBe false
		}
	}

	test("with nothing but buttons left the screen knows it, with nothing at all it is empty") {
		browse(rows(spec("a"), buttons)) {
			start()
			model.onlyButtons.value shouldBe true
			model.status.value shouldBe RowsStatus.READY
		}
		browse(rows(spec("a"), spec("b"))) {
			start()
			model.status.value shouldBe RowsStatus.EMPTY
		}
		browse(rows()) {
			start()
			model.status.value shouldBe RowsStatus.EMPTY
		}
	}

	test("only the rows near the focus are asked for, empty ones make room for more") {
		val specs = List(40) { spec("r$it") }
		browse(BrowseRowsSource(specs)) {
			specs.filterIndexed { index, _ -> index % 2 == 1 }.forEach { server[it.key] = listOf(movie("M")) }
			start()
			shown().size shouldBe BROWSE_ROWS_AHEAD
			loaded().size shouldBe BROWSE_ROWS_AHEAD * 2

			focus("r5", 0)
			shown().last() shouldBe "r17"
			loaded().toSet().size shouldBe loaded().size
		}
	}

	test("rows come in their order, a slow one holds the others back only for a moment") {
		browse(rows(spec("slow"), spec("b"))) {
			server["slow"] = listOf(movie("S"))
			server["b"] = listOf(movie("B"))
			val answer = CompletableDeferred<Unit>()
			before["slow"] = { answer.await() }
			start()
			shown().shouldBeEmpty()
			model.status.value shouldBe RowsStatus.LOADING
			settle(BROWSE_ROW_PATIENCE_MS)
			shown() shouldBe listOf("b")
			answer.complete(Unit)
			settle()
			shown() shouldBe listOf("slow", "b")
		}
	}

	test("a long row loads page by page as the focus nears its end, counted without the buttons") {
		browse(rows(spec("a", pageSize = 10).copy(buttons = listOf(BrowseButton.FAVORITE_SONGS), keepWithoutItems = true))) {
			server["a"] = movies(25)
			start()
			row("a").entries.size shouldBe 11
			focus("a", 4)
			requests.size shouldBe 1
			focus("a", 6)
			requests.last().toString() shouldBe "a@10+10"
			row("a").entries.size shouldBe 21
			focus("a", 20)
			row("a").entries.size shouldBe 26
			focus("a", 25)
			requests.size shouldBe 3
		}
	}

	test("a failed page is asked for again with the next step, the loaded items stay") {
		browse(rows(spec("a", pageSize = 10))) {
			server["a"] = movies(20)
			start()
			before["a"] = { error("offline") }
			focus("a", 8)
			row("a").entries.size shouldBe 10
			before.clear()
			focus("a", 9)
			row("a").entries.size shouldBe 20
		}
	}

	test("a row that loads again asks for as many as it had") {
		browse(rows(spec("a", pageSize = 10, triggers = setOf(ChangeTriggerType.LibraryUpdated)))) {
			server["a"] = movies(30)
			start()
			focus("a", 9)
			row("a").entries.size shouldBe 20
			happened[ChangeTriggerType.LibraryUpdated] = now.plusMillis(1)
			items[server.getValue("a")[9].id] = { server.getValue("a")[9] }
			comeBack()
			requests.last().toString() shouldBe "a@0+20"
			row("a").entries.size shouldBe 20
		}
	}

	test("a server that does not answer is asked again, the screen says so meanwhile") {
		browse(BrowseRowsSource(List(20) { spec("r$it") })) {
			List(20) { "r$it" }.forEach { before[it] = { error("offline") } }
			start()
			model.status.value shouldBe RowsStatus.UNREACHABLE
			before.clear()
			server["r0"] = listOf(movie("A"))
			settle(3_000)
			names("r0") shouldBe listOf("A")
			model.status.value shouldBe RowsStatus.READY
		}
	}

	test("nothing is repeated while the screen is left") {
		browse(rows(spec("a"))) {
			before["a"] = { error("offline") }
			start()
			model.onPaused()
			settle(60_000)
			requests.size shouldBe 2 - 1
			model.onResumed()
			settle(3_000)
			requests.size shouldBe 2
		}
	}

	test("a row the server refuses is empty, not asked for again") {
		browse(rows(spec("a"), buttons)) {
			before["a"] = { throw InvalidStatusException(403) }
			start()
			settle(60_000)
			requests.size shouldBe 1
			shown() shouldBe listOf("views")
		}
	}

	test("the way back loads only rows whose content changed since") {
		val a = spec("a", triggers = setOf(ChangeTriggerType.MoviePlayback))
		browse(rows(a, spec("b", triggers = setOf(ChangeTriggerType.TvPlayback)))) {
			server["a"] = listOf(movie("A"))
			server["b"] = listOf(movie("B"))
			start()
			val before = row("b")
			happened[ChangeTriggerType.MoviePlayback] = now
			server["a"] = listOf(movie("A2"))
			comeBack()
			loaded() shouldBe listOf("a", "b", "a")
			names("a") shouldBe listOf("A2")
			row("b") shouldBeSameInstanceAs before
		}
	}

	test("what was watched on another device loads the rows that show such marks again") {
		browse(rows(spec("a", triggers = setOf(ChangeTriggerType.TvPlayback)), spec("b"))) {
			server["a"] = listOf(movie("A"))
			server["b"] = listOf(movie("B"))
			start()
			happened[ChangeTriggerType.UserDataUpdate] = now
			comeBack()
			loaded() shouldBe listOf("a", "b", "a")
		}
	}

	test("live TV asks for its rows and their items again on the way back, unchanged rows stay the same") {
		var top = listOf(movie("Rec"))
		val base = listOf(spec("on"), buttons)
		val source = BrowseRowsSource(base, changing = true) {
			listOf(spec("top").copy(query = BrowseRowQuery.Fixed(top))) + base
		}
		browse(source) {
			server["on"] = listOf(movie("Now"))
			start()
			shown() shouldBe listOf("top", "on", "views")
			val before = row("views")
			top = listOf(movie("Rec2"))
			server["on"] = listOf(movie("Next"))
			comeBack()
			names("top") shouldBe listOf("Rec2")
			names("on") shouldBe listOf("Next")
			row("views") shouldBeSameInstanceAs before
		}
	}

	test("the known rows show while the list of rows fails, and it is asked for again") {
		var fail = true
		val source = BrowseRowsSource(listOf(buttons)) {
			if (fail) error("offline")
			listOf(spec("a"), buttons)
		}
		browse(source) {
			server["a"] = listOf(movie("A"))
			start()
			shown() shouldBe listOf("views")
			fail = false
			settle(3_000)
			shown() shouldBe listOf("a", "views")
		}
	}

	test("a screen that has to ask for its rows says when the server does not answer") {
		browse(BrowseRowsSource(null) { error("offline") }) {
			model.setFactory(BrowseCards)
			model.status.value shouldBe RowsStatus.LOADING
			model.onResumed()
			settle()
			model.status.value shouldBe RowsStatus.UNREACHABLE
		}
	}

	test("programs that are over or began leave their row while the screen stays open") {
		for (airing in listOf(true, false)) browse(
			rows(spec("programs").copy(query = BrowseRowQuery.Programs(GetRecommendedProgramsRequest(isAiring = airing))))
		) {
			fun program(name: String, minutes: Long) = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.PROGRAM, name = name).let {
				val time = LocalDateTime.ofInstant(now, ZoneId.systemDefault()).plusMinutes(minutes)
				if (airing) it.copy(endDate = time) else it.copy(startDate = time)
			}
			server["programs"] = listOf(program("First", 3))
			start()
			names("programs") shouldBe listOf("First")
			server["programs"] = listOf(program("Second", 60))
			settle(120_000)
			requests.size shouldBe 1
			settle(120_000)
			names("programs") shouldBe listOf("Second")
			settle(600_000)
			requests.size shouldBe 2
		}
	}

	test("a deleted item is gone from every row, the last one takes its row along") {
		browse(rows(spec("a"), spec("b"), buttons)) {
			val item = movie("X")
			server["a"] = listOf(item)
			server["b"] = listOf(movie("B"), item)
			start()
			deleted = item.id
			comeBack()
			shown() shouldBe listOf("b", "views")
			names("b") shouldBe listOf("B")
			deleted.shouldBeNull()
		}
	}

	test("a cancelled recording leaves the list of recordings, not what is on now") {
		browse(rows(spec("timers"), spec("now"), buttons)) {
			val program = movie("P").copy(type = BaseItemKind.PROGRAM)
			server["timers"] = listOf(program.copy(locationType = LocationType.VIRTUAL), movie("T"))
			server["now"] = listOf(program)
			start()
			deleted = program.id
			comeBack()
			names("timers") shouldBe listOf("T")
			names("now") shouldBe listOf("P")
			deleted.shouldBeNull()
		}
	}

	test("a changed item is refreshed in every row, one the server no longer knows is removed") {
		browse(rows(spec("a"), spec("b"))) {
			val item = movie("X")
			server["a"] = listOf(item, movie("A"))
			server["b"] = listOf(item)
			start()
			items[item.id] = { item.copy(name = "Y") }
			model.onItemChanged(item.id)
			settle()
			names("a") shouldBe listOf("Y", "A")
			names("b") shouldBe listOf("Y")

			items[item.id] = { throw InvalidStatusException(404) }
			model.onItemChanged(item.id)
			settle()
			names("a") shouldBe listOf("A")
			shown() shouldNotContain "b"
		}
	}

	test("a planned recording is not looked up, the server does not know it") {
		val planned = movie("Planned").copy(type = BaseItemKind.PROGRAM, locationType = LocationType.VIRTUAL)
		browse(rows(spec("day").copy(query = BrowseRowQuery.Fixed(listOf(planned))))) {
			start()
			focus("day", 0)
			var asked = false
			items[planned.id] = { asked = true; throw InvalidStatusException(404) }
			comeBack()
			asked shouldBe false
			names("day") shouldBe listOf("Planned")
		}
	}

	test("a missing episode is refreshed like any other item") {
		val missing = movie("Missing").copy(type = BaseItemKind.EPISODE, locationType = LocationType.VIRTUAL)
		browse(rows(spec("a"))) {
			server["a"] = listOf(missing)
			start()
			items[missing.id] = { missing.copy(name = "Seen") }
			model.onItemChanged(missing.id)
			settle()
			names("a") shouldBe listOf("Seen")
		}
	}

	test("a row that comes above the shown ones or fills later never takes them off the screen") {
		var top = emptyList<BaseItemDto>()
		val base = listOf(spec("empty"), spec("on"), buttons)
		val source = BrowseRowsSource(base, changing = true) {
			(if (top.isEmpty()) emptyList() else listOf(spec("top").copy(query = BrowseRowQuery.Fixed(top)))) + base
		}
		browse(source) {
			server["on"] = listOf(movie("Now"))
			start()
			shown() shouldBe listOf("on", "views")
			val seen = mutableListOf<List<String>>()
			val watch = model.viewModelScope.launch(UnconfinedTestDispatcher(scheduler)) {
				model.column.collect { rows -> seen += rows.map { it.key } }
			}
			top = listOf(movie("Rec"))
			server["empty"] = listOf(movie("Half seen"))
			before["on"] = { delay(100) }
			comeBack()
			watch.cancel()
			shown() shouldBe listOf("top", "empty", "on", "views")
			seen.forEach { it.takeLast(2) shouldBe listOf("on", "views") }
		}
	}

	test("a cancelled recording does not come back while the list of recordings is asked for") {
		val rec = movie("Rec")
		var answer: suspend () -> List<BaseItemDto> = { listOf(rec) }
		val source = BrowseRowsSource(listOf(buttons), changing = true) {
			listOf(spec("top").copy(query = BrowseRowQuery.Fixed(answer()))) + buttons
		}
		browse(source) {
			start()
			shown() shouldBe listOf("top", "views")
			deleted = rec.id
			answer = { error("offline") }
			comeBack()
			shown() shouldBe listOf("views")
		}
	}

	test("a title that changes with the day changes on the shown row") {
		var day = "Tomorrow"
		val cards = object : BrowseRowFactory by BrowseCards {
			override fun title(title: BrowseRowTitle) = day
		}
		browse(rows(spec("a", triggers = setOf(ChangeTriggerType.LibraryUpdated)))) {
			server["a"] = listOf(movie("A"))
			model.setFactory(cards)
			model.onResumed()
			settle()
			row("a").title shouldBe "Tomorrow"
			day = "Today"
			happened[ChangeTriggerType.LibraryUpdated] = now.plusMillis(1)
			comeBack()
			row("a").title shouldBe "Today"
		}
	}

	test("cards of another factory are never taken over, also when an answer comes in between") {
		fun cards(size: Float) = object : BrowseRowFactory by BrowseCards {
			override fun entry(style: BrowseCardStyle, content: BrowseContent, key: String) =
				BrowseCards.entry(style, content, key).let { RowEntry(it.row, it.model.copy(widthDp = size)) }
		}
		browse(rows(spec("a"))) {
			val item = movie("A")
			server["a"] = listOf(item, movie("B"))
			model.setFactory(cards(1f))
			model.onResumed()
			settle()
			items[item.id] = { item.copy(name = "A2") }
			model.setFactory(cards(2f))
			model.onItemChanged(item.id)
			settle()
			row("a").entries.map { it.model.widthDp } shouldBe listOf(2f, 2f)
		}
	}

	test("rows given to the screen later: unchanged ones stay, new ones come, dropped ones go") {
		browse(BrowseRowsSource(initial = null)) {
			for (key in listOf("a", "b", "c")) server[key] = listOf(movie(key))
			start()
			model.settled.value shouldBe false
			model.status.value shouldBe RowsStatus.LOADING

			model.setRows(listOf(spec("a"), spec("b")))
			settle()
			shown() shouldBe listOf("a", "b")
			val a = row("a")

			model.setRows(listOf(spec("a"), spec("c")))
			settle()
			shown() shouldBe listOf("a", "c")
			row("a") shouldBeSameInstanceAs a
			loaded() shouldBe listOf("a", "b", "c")
		}
	}

	test("rows that were answered before the cards could be built show with the first factory") {
		browse(BrowseRowsSource(initial = null)) {
			server["a"] = listOf(movie("A"))
			model.setRows(listOf(spec("a")))
			settle()
			shown().shouldBeEmpty()
			start()
			names("a") shouldBe listOf("A")
			loaded() shouldBe listOf("a")
		}
	}

	test("the screen is settled once no row is waited for, also when all are empty") {
		browse(BrowseRowsSource(initial = null)) {
			val answer = CompletableDeferred<Unit>()
			before["b"] = { answer.await() }
			start()
			model.setRows(listOf(spec("a"), spec("b")))
			settle()
			model.settled.value shouldBe false
			answer.complete(Unit)
			settle()
			model.settled.value shouldBe true
			shown().shouldBeEmpty()

			model.setRows(emptyList())
			model.settled.value shouldBe true
		}
	}

	test("a title taken off a row in its menu leaves it at once") {
		browse(rows(spec("a", triggers = setOf(ChangeTriggerType.MoviePlayback)), spec("b"))) {
			val (gone, stays) = movies(2)
			server["a"] = listOf(gone, stays)
			server["b"] = listOf(gone)
			start()
			server["a"] = listOf(stays)
			items[gone.id] = { gone }
			happened[ChangeTriggerType.MoviePlayback] = now.plusMillis(1)
			model.onItemChanged(gone.id)
			settle()
			names("a") shouldBe listOf("1")
			names("b") shouldBe listOf("0")
		}
	}

	test("a change on the screen itself loads only the rows that depend on it") {
		browse(rows(spec("a", triggers = setOf(ChangeTriggerType.MoviePlayback)), spec("b"))) {
			server["a"] = listOf(movie("A"))
			server["b"] = listOf(movie("B"))
			start()
			model.reloadOutdated()
			settle()
			loaded() shouldBe listOf("a", "b")

			happened[ChangeTriggerType.MoviePlayback] = now.plusMillis(1)
			settle()
			model.reloadOutdated()
			settle()
			loaded() shouldBe listOf("a", "b", "a")
		}
	}
})
