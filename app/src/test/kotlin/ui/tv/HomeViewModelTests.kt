package org.jellyfin.androidtv.ui.tv

import androidx.lifecycle.viewModelScope
import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.kotest.matchers.types.shouldNotBeSameInstanceAs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.jellyfin.androidtv.constant.ChangeTriggerType
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.data.repository.ItemListStore
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.ui.itemhandling.AudioQueueBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.userData
import org.jellyfin.androidtv.ui.tv.card.CardModel
import org.jellyfin.androidtv.ui.tv.home.HOME_SERVER_CHANGE_DEBOUNCE_MS
import org.jellyfin.androidtv.ui.tv.home.HomeRowDef
import org.jellyfin.androidtv.ui.tv.home.HomeRowFactory
import org.jellyfin.androidtv.ui.tv.home.HomeRowQuery
import org.jellyfin.androidtv.ui.tv.home.HomeRowSettings
import org.jellyfin.androidtv.ui.tv.home.HomeViewModel
import org.jellyfin.androidtv.ui.tv.home.LIBRARIES_LATE_MS
import org.jellyfin.androidtv.ui.tv.rows.ItemRow
import org.jellyfin.androidtv.ui.tv.rows.ROW_RETURN_DELAY_MS
import org.jellyfin.androidtv.ui.tv.rows.RowEntry
import org.jellyfin.androidtv.ui.tv.rows.RowRefreshSignals
import org.jellyfin.androidtv.ui.tv.rows.RowsStatus
import org.jellyfin.androidtv.ui.tv.rows.SELECTION_SETTLE_MS
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.MediaType
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

private fun film(name: String, played: Boolean = false) =
	BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, name = name, userData = userData(favorite = false, played = played))

private fun card(row: BaseRowItem, key: String) = RowEntry(row, CardModel(key, row.itemId, null, null, null, null, 0f, 0f, 0))

private object Cards : HomeRowFactory {
	override fun title(def: HomeRowDef) = def.key
	override fun entry(def: HomeRowDef, item: BaseItemDto, key: String) = card(BaseItemDtoBaseRowItem(item, staticHeight = true), key)
	override fun buttons(def: HomeRowDef, manage: Boolean) = listOf(card(BaseItemDtoBaseRowItem(film("Guide")), "guide"))
	override val nowPlayingTitle = "playing"
	override fun track(track: BaseRowItem, key: String) = card(track, key)
}

private val resume = HomeRowQuery.Resume(MediaType.VIDEO)
private val nextUp = HomeRowQuery.NextUp(0)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTests : FunSpec({
	val directory = tempdir()

	class Home(private val scope: TestScope, sections: List<HomeSectionType>, val user: String = UUID.randomUUID().toString()) {
		var settings = HomeRowSettings(sections)
		var settingsReady = CompletableDeferred(Unit)
		val answers = mutableMapOf<HomeRowQuery, () -> List<BaseItemDto>>()
		val requests = mutableListOf<HomeRowQuery>()
		val libraries = MutableStateFlow<List<BaseItemDto>?>(emptyList())
		val items = mutableMapOf<UUID, () -> BaseItemDto>()
		val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 10)
		val arrived = MutableStateFlow(0)
		var reported = CompletableDeferred(Unit)
		val playing = MutableStateFlow<List<BaseRowItem>>(emptyList())
		var deleted: UUID? = null
		val happened = mutableMapOf<ChangeTriggerType, Instant>()
		val now: Instant get() = Instant.ofEpochMilli(scope.testScheduler.currentTime)

		val model = HomeViewModel(
			settings = { settingsReady.await(); settings },
			userViews = object : UserViewsRepository {
				override val views: Flow<Collection<BaseItemDto>> = libraries.filterNotNull()
				override val knownViews get() = libraries.value.orEmpty()
				override fun refresh() = Unit
				override fun isSupported(collectionType: CollectionType?) = true
				override fun allowViewSelection(collectionType: CollectionType?) = true
				override fun allowGridView(collectionType: CollectionType?) = true
			},
			loader = { query -> requests += query; answers[query]?.invoke().orEmpty() },
			store = ItemListStore({ directory }, { user }, ioContext = StandardTestDispatcher(scope.testScheduler)),
			signals = object : RowRefreshSignals {
				override fun deletedItemId() = deleted
				override fun deletionHandled() { deleted = null }
				override fun last(trigger: ChangeTriggerType) = happened[trigger]
				override suspend fun awaitPlaybackReported() { reported.await() }
			},
			itemLoader = { id -> items.getValue(id)() },
			serverChanges = changes,
			settingsArrived = arrived,
			nowPlaying = playing,
			workContext = StandardTestDispatcher(scope.testScheduler),
			now = { now },
		)

		fun start() {
			model.setFactory(Cards)
			model.onResumed()
			settle()
		}

		fun settle(ms: Long = 600) {
			scope.testScheduler.advanceTimeBy(ms)
			scope.testScheduler.runCurrent()
		}

		fun rows() = model.column.value.filterIsInstance<ItemRow>()
		fun names(row: String) = rows().firstOrNull { it.key == row }?.entries?.map { it.row.baseItem?.name }
	}

	fun home(sections: List<HomeSectionType>, user: String = UUID.randomUUID().toString(), block: suspend Home.() -> Unit) = runTest {
		Dispatchers.setMain(StandardTestDispatcher(testScheduler))
		val home = Home(this, sections, user)
		try {
			home.block()
		} finally {
			home.model.viewModelScope.cancel()
			Dispatchers.resetMain()
		}
	}

	val sections = listOf(HomeSectionType.RESUME, HomeSectionType.NEXT_UP)

	test("rows without items are not shown, with nothing at all the screen says so") {
		home(sections) {
			answers[nextUp] = { listOf(film("A")) }
			start()
			rows().map { it.key } shouldBe listOf("nextup")
			model.status.value shouldBe RowsStatus.READY
			answers.clear()
			model.reload()
			settle()
			rows().shouldBeEmpty()
			model.status.value shouldBe RowsStatus.EMPTY
		}
	}

	test("without the server the screen shows the last known rows instead of crashing, and asks again") {
		val user = UUID.randomUUID().toString()
		home(sections, user) {
			answers[resume] = { listOf(film("Kept")) }
			start()
		}
		home(sections, user) {
			libraries.value = null
			answers[resume] = { error("offline") }
			answers[nextUp] = { error("offline") }
			start()
			names("resume") shouldBe listOf("Kept")
			answers[resume] = { listOf(film("Fresh")) }
			settle(3_000)
			names("resume") shouldBe listOf("Fresh")
		}
	}

	test("nothing stored and no server: unreachable, then the rows once it answers") {
		home(sections) {
			answers[resume] = { error("offline") }
			answers[nextUp] = { error("offline") }
			start()
			model.status.value shouldBe RowsStatus.UNREACHABLE
			answers[resume] = { listOf(film("Back")) }
			answers[nextUp] = { emptyList() }
			settle(3_000)
			names("resume") shouldBe listOf("Back")
		}
	}

	test("a failed reload keeps the cards, nothing is asked while the screen is hidden") {
		home(sections) {
			answers[resume] = { listOf(film("A")) }
			start()
			model.onPaused()
			answers[resume] = { error("offline") }
			model.reload()
			settle(20_000)
			names("resume") shouldBe listOf("A")
			requests.count { it == resume } shouldBe 2
		}
	}

	test("the user signs in late: the rows still come") {
		home(sections) {
			settingsReady = CompletableDeferred()
			answers[resume] = { listOf(film("A")) }
			start()
			settle(60_000)
			model.status.value shouldBe RowsStatus.LOADING
			settingsReady.complete(Unit)
			settle()
			names("resume") shouldBe listOf("A")
		}
	}

	test("settings of the account that come after the sign in change the rows by themselves") {
		home(sections) {
			answers[resume] = { listOf(film("A")) }
			answers[nextUp] = { listOf(film("B")) }
			start()
			settings = settings.copy(sections = listOf(HomeSectionType.NEXT_UP))
			settle()
			(rows().size > 1) shouldBe true
			arrived.value++
			settle()
			rows().map { it.key } shouldBe listOf("nextup")
		}
	}

	test("a refreshed row keeps the cards of items that did not change") {
		home(sections) {
			val same = film("Same")
			val changing = film("Changing")
			answers[resume] = { listOf(same, changing) }
			start()
			val before = rows().single().entries
			answers[resume] = { listOf(same, changing.copy(userData = userData(favorite = true, played = false))) }
			model.reload()
			settle()
			val after = rows().single().entries
			after[0] shouldBeSameInstanceAs before[0]
			after[1] shouldNotBeSameInstanceAs before[1]
		}
	}

	test("coming back reloads only rows whose content changed, after the way in") {
		home(sections) {
			answers[resume] = { listOf(film("A")) }
			answers[nextUp] = { listOf(film("B")) }
			start()
			model.onPaused()
			requests.clear()
			happened[ChangeTriggerType.MoviePlayback] = now
			model.onResumed()
			settle(ROW_RETURN_DELAY_MS / 2)
			requests.shouldBeEmpty()
			settle(ROW_RETURN_DELAY_MS)
			requests shouldBe listOf(resume)
		}
	}

	test("coming back the rows wait until the server knows the playback") {
		home(sections) {
			start()
			model.onPaused()
			requests.clear()
			happened[ChangeTriggerType.MoviePlayback] = now
			reported = CompletableDeferred()
			model.onResumed()
			settle(ROW_RETURN_DELAY_MS + 1_000)
			requests.shouldBeEmpty()
			reported.complete(Unit)
			settle()
			requests shouldBe listOf(resume)
		}
	}

	test("a burst of server messages reloads once, none while hidden") {
		home(sections) {
			start()
			requests.clear()
			repeat(5) { changes.tryEmit(Unit); settle(240) }
			settle(HOME_SERVER_CHANGE_DEBOUNCE_MS + 600)
			requests.count { it == resume } shouldBe 1
			model.onPaused()
			settle()
			changes.tryEmit(Unit)
			settle(HOME_SERVER_CHANGE_DEBOUNCE_MS * 2)
			requests.count { it == resume } shouldBe 1
		}
	}

	test("a deleted item leaves every row and the deletion is handled") {
		home(sections) {
			val gone = film("Gone")
			answers[resume] = { listOf(gone, film("A")) }
			answers[nextUp] = { listOf(gone) }
			start()
			model.onPaused()
			deleted = gone.id
			model.onResumed()
			settle()
			names("resume") shouldBe listOf("A")
			names("nextup").shouldBeNull()
			deleted.shouldBeNull()
		}
	}

	test("with a series its episodes go too") {
		home(sections) {
			val series = UUID.randomUUID()
			answers[resume] = { listOf(film("Episode").copy(type = BaseItemKind.EPISODE, seriesId = series), film("A")) }
			start()
			model.onPaused()
			deleted = series
			model.onResumed()
			settle()
			names("resume") shouldBe listOf("A")
			deleted.shouldBeNull()
		}
	}

	test("a program that is on now is asked for again once it ended, only while the screen is visible") {
		home(listOf(HomeSectionType.LIVE_TV)) {
			settings = settings.copy(liveTvAccess = true)
			fun program(name: String, minutes: Long) = film(name).copy(
				type = BaseItemKind.PROGRAM,
				endDate = LocalDateTime.ofInstant(now.plusSeconds(minutes * 60), ZoneId.systemDefault()),
			)
			answers[HomeRowQuery.OnNow] = { listOf(program("First", 3)) }
			start()
			answers[HomeRowQuery.OnNow] = { listOf(program("Second", 30)) }
			settle(2 * 60_000)
			names("livetv") shouldBe listOf("First")
			model.onPaused()
			settle(5 * 60_000)
			names("livetv") shouldBe listOf("First")
			model.onResumed()
			settle(ROW_RETURN_DELAY_MS + 600)
			names("livetv") shouldBe listOf("Second")
			requests.count { it == HomeRowQuery.OnNow } shouldBe 2

			answers[HomeRowQuery.OnNow] = { listOf(program("Third", 30)) }
			settle(32 * 60_000)
			names("livetv") shouldBe listOf("Third")
		}
	}

	test("a program whose recording was cancelled goes on running") {
		home(sections) {
			val program = film("Running").copy(type = BaseItemKind.PROGRAM)
			answers[resume] = { listOf(program) }
			start()
			model.onPaused()
			deleted = program.id
			model.onResumed()
			settle()
			names("resume") shouldBe listOf("Running")
			deleted shouldBe program.id
		}
	}

	test("a changed item is refreshed in every row and in the header, one that is gone is removed") {
		home(sections) {
			val item = film("Item")
			answers[resume] = { listOf(item) }
			answers[nextUp] = { listOf(item, film("Other")) }
			start()
			model.selector.onFocused("resume", item.id.toString())
			settle(SELECTION_SETTLE_MS * 2)
			items[item.id] = { item.copy(name = "Renamed") }
			model.onItemChanged(item.id)
			settle()
			names("resume") shouldBe listOf("Renamed")
			names("nextup") shouldBe listOf("Renamed", "Other")
			model.selector.selection.value?.entry?.row?.baseItem?.name shouldBe "Renamed"

			items[item.id] = { throw InvalidStatusException(404) }
			model.onItemChanged(item.id)
			settle()
			names("resume").shouldBeNull()
			names("nextup") shouldBe listOf("Other")
		}
	}

	test("the row of the favorites follows the heart at once") {
		home(listOf(HomeSectionType.FAVORITES)) {
			val item = film("Item")
			answers[HomeRowQuery.Favorites] = { listOf(item) }
			start()
			rows().size shouldBe 1

			answers[HomeRowQuery.Favorites] = { emptyList() }
			items[item.id] = { item }
			happened[ChangeTriggerType.FavoriteUpdate] = now
			model.onItemChanged(item.id)
			settle()
			rows().shouldBeEmpty()
		}
	}

	test("a title that is not to be continued any longer leaves its row at once") {
		home(sections) {
			val item = film("Item")
			answers[resume] = { listOf(item) }
			start()
			rows().size shouldBe 1

			answers[resume] = { emptyList() }
			items[item.id] = { item }
			happened[ChangeTriggerType.MoviePlayback] = now
			model.onItemChanged(item.id)
			settle()
			rows().shouldBeEmpty()
		}
	}

	test("header and backdrop wait until the selection rests") {
		home(sections) {
			val films = List(3) { film("Film $it") }
			answers[resume] = { films }
			start()
			model.selector.selection.value.shouldBeNull()
			films.forEach { model.selector.onFocused("resume", it.id.toString()); settle(SELECTION_SETTLE_MS / 2) }
			model.selector.selection.value.shouldBeNull()
			settle(SELECTION_SETTLE_MS * 2)
			model.selector.selection.value.shouldNotBeNull().entry?.row?.itemId shouldBe films.last().id
		}
	}

	test("new settings change the rows at once, those that stay are not asked again") {
		home(sections) {
			answers[resume] = { listOf(film("A")) }
			answers[nextUp] = { listOf(film("B")) }
			start()
			requests.clear()
			settings = settings.copy(sections = listOf(HomeSectionType.NEXT_UP, HomeSectionType.RESUME), nextUpMaxDays = 7)
			answers[HomeRowQuery.NextUp(7)] = { listOf(film("C")) }
			model.refreshSettings()
			settle()
			rows().map { it.key } shouldBe listOf("nextup", "resume")
			names("nextup") shouldBe listOf("C")
			requests shouldBe listOf(HomeRowQuery.NextUp(7))
		}
	}

	test("a changed row keeps its cards until the new answer is there") {
		home(sections) {
			answers[nextUp] = { listOf(film("B")) }
			start()
			settings = settings.copy(nextUpMaxDays = 7)
			answers[HomeRowQuery.NextUp(7)] = { error("offline") }
			model.refreshSettings()
			settle()
			names("nextup") shouldBe listOf("B")
		}
	}

	test("a row the user may not see is empty, not asked for again and again") {
		home(sections) {
			answers[resume] = { throw InvalidStatusException(403) }
			start()
			model.status.value shouldBe RowsStatus.EMPTY
			settle(120_000)
			requests.count { it == resume } shouldBe 1
		}
	}

	test("only latest rows and no libraries: says that the server does not answer") {
		home(listOf(HomeSectionType.LATEST_MEDIA)) {
			libraries.value = null
			start()
			model.status.value shouldBe RowsStatus.LOADING
			settle(LIBRARIES_LATE_MS)
			model.status.value shouldBe RowsStatus.UNREACHABLE
			libraries.value = emptyList()
			settle()
			model.status.value shouldBe RowsStatus.EMPTY
		}
	}

	test("a new library gets its row") {
		home(listOf(HomeSectionType.LATEST_MEDIA)) {
			val library = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.COLLECTION_FOLDER, name = "New")
			answers[HomeRowQuery.Latest(library.id)] = { listOf(film("A")) }
			start()
			rows().shouldBeEmpty()
			libraries.value = listOf(library)
			settle()
			names("latestmedia:${library.id}") shouldBe listOf("A")
		}
	}

	test("what was watched or marked elsewhere shows in the latest rows too") {
		home(listOf(HomeSectionType.LATEST_MEDIA)) {
			val library = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.COLLECTION_FOLDER, name = "Films")
			val latest = HomeRowQuery.Latest(library.id)
			answers[latest] = { listOf(film("A")) }
			libraries.value = listOf(library)
			start()
			listOf(
				ChangeTriggerType.MoviePlayback, ChangeTriggerType.TvPlayback, ChangeTriggerType.MusicPlayback, ChangeTriggerType.FavoriteUpdate,
			).forEach { trigger ->
				model.onPaused()
				requests.clear()
				happened.clear()
				happened[trigger] = now
				model.onResumed()
				settle(ROW_RETURN_DELAY_MS * 2)
				requests shouldBe listOf(latest)
			}
		}
	}

	test("what changed on another device while another screen was open shows on the way back, and nothing loads without a change") {
		home(sections + HomeSectionType.ACTIVE_RECORDINGS) {
			start()
			model.onPaused()
			requests.clear()
			model.onResumed()
			settle(ROW_RETURN_DELAY_MS * 2)
			requests.shouldBeEmpty()
			model.onPaused()
			settle()
			happened[ChangeTriggerType.UserDataUpdate] = now
			model.onResumed()
			settle(ROW_RETURN_DELAY_MS * 2)
			// Recordings do not depend on it
			requests shouldBe listOf(resume, nextUp)
		}
	}

	test("the Live TV buttons only show with programs on air") {
		home(listOf(HomeSectionType.LIVE_TV)) {
			settings = settings.copy(liveTvAccess = true)
			start()
			rows().shouldBeEmpty()
			model.status.value shouldBe RowsStatus.EMPTY
			answers[HomeRowQuery.OnNow] = { listOf(film("News")) }
			model.reload()
			settle()
			rows().map { it.key } shouldBe listOf("livetv-buttons", "livetv")
		}
	}

	test("the music queue is on top while it plays") {
		home(sections) {
			answers[resume] = { listOf(film("A")) }
			start()
			playing.value = listOf(BaseItemDtoBaseRowItem(film("Track")))
			settle()
			rows().map { it.key } shouldBe listOf(HomeViewModel.NOW_PLAYING_KEY, "resume")
			playing.value = emptyList()
			settle()
			rows().map { it.key } shouldBe listOf("resume")
		}
	}

	test("a track that is in the queue twice keeps its card when the queue moves up") {
		home(sections) {
			start()
			val (a, b) = listOf(film("A"), film("B"))
			val (first, second, third) = listOf(a, b, a).map { AudioQueueBaseRowItem(QueueEntry().apply { baseItem = it }) }
			fun keys() = (rows().single { it.key == HomeViewModel.NOW_PLAYING_KEY } as ItemRow).entries.map { it.model.key }

			playing.value = listOf(first, second, third)
			settle()
			val before = keys()
			before.toSet().size shouldBe 3

			// Built anew with every change, like the queue does it
			playing.value = listOf(second, AudioQueueBaseRowItem(third.queueEntry))
			settle()
			keys() shouldBe before.drop(1)
		}
	}
})
