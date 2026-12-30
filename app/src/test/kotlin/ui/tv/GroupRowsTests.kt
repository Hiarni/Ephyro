package org.jellyfin.androidtv.ui.tv

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.ui.favorites.FavoritesViewModel
import org.jellyfin.androidtv.ui.favorites.MarkedList
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.userData
import org.jellyfin.androidtv.ui.search.SearchHistory
import org.jellyfin.androidtv.ui.search.SearchRepository
import org.jellyfin.androidtv.ui.search.SearchViewModel
import org.jellyfin.androidtv.ui.tv.card.CardModel
import org.jellyfin.androidtv.ui.tv.rows.GroupRowFactory
import org.jellyfin.androidtv.ui.tv.rows.RowEntry
import org.jellyfin.androidtv.ui.tv.rows.SELECTION_SETTLE_MS
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.time.Instant
import java.util.UUID

private object GroupCards : GroupRowFactory {
	override fun title(labelRes: Int) = "$labelRes"
	override fun entry(item: BaseItemDto, key: String) =
		RowEntry(BaseItemDtoBaseRowItem(item), CardModel(key, item.id, null, null, null, null, 0f, 0f, 0))
}

private fun item(name: String, kind: BaseItemKind = BaseItemKind.MOVIE, favorite: Boolean = true) =
	BaseItemDto(id = UUID.randomUUID(), type = kind, name = name, userData = userData(favorite = favorite, played = false))

@OptIn(ExperimentalCoroutinesApi::class)
class GroupRowsTests : FunSpec({
	fun <T : ViewModel> screen(create: TestScope.() -> T, block: suspend TestScope.(T) -> Unit) = runTest {
		Dispatchers.setMain(StandardTestDispatcher(testScheduler))
		val model = create()
		try {
			block(model)
		} finally {
			model.viewModelScope.cancel()
			Dispatchers.resetMain()
		}
	}

	context("favorites") {
		val answers = mutableMapOf<BaseItemKind, () -> List<BaseItemDto>>()
		val items = mutableMapOf<UUID, () -> BaseItemDto>()
		var requests = 0
		fun names(model: FavoritesViewModel) = model.state.value.rows?.map { row -> row.entries.map { it.row.baseItem?.name } }

		fun favorites(duration: Long = 0, block: suspend TestScope.(FavoritesViewModel) -> Unit) {
			answers.clear()
			requests = 0
			screen({
				FavoritesViewModel(
					loader = { kind ->
						requests++
						// What the server knew when it was asked
						val answer = runCatching { answers[kind]?.invoke().orEmpty() }
						delay(duration)
						answer.getOrThrow()
					},
					itemLoader = { items.getValue(it)() },
					workContext = StandardTestDispatcher(testScheduler),
				).also { it.setFactory(GroupCards) }
			}, block)
		}

		test("the watchlist asks for films and series only and drops what was seen or taken off") {
			val film = item("Film")
			fun marked(played: Boolean) = film.copy(
				userData = ItemTestItems.userData(played = played).copy(likes = true),
			)
			val asked = mutableListOf<BaseItemKind>()
			screen({
				FavoritesViewModel(
					loader = { kind -> asked += kind; if (kind == BaseItemKind.MOVIE) listOf(marked(played = false)) else emptyList() },
					itemLoader = { marked(played = true) },
					workContext = StandardTestDispatcher(testScheduler),
					list = MarkedList.WATCHLIST,
				).also { it.setFactory(GroupCards) }
			}) { model ->
				model.onResumed()
				runCurrent()
				asked shouldBe listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES)
				names(model) shouldBe listOf(listOf("Film"))
				model.onItemChanged(film.id)
				runCurrent()
				names(model) shouldBe emptyList()
			}
		}

		test("one row per kind in a fixed order, empty kinds have none") {
			favorites { model ->
				answers[BaseItemKind.PERSON] = { listOf(item("Actor", BaseItemKind.PERSON)) }
				answers[BaseItemKind.SEASON] = { listOf(item("Season", BaseItemKind.SEASON)) }
				answers[BaseItemKind.MOVIE] = { listOf(item("Film")) }
				model.state.value.rows.shouldBeNull()
				model.onResumed()
				runCurrent()
				names(model) shouldBe listOf(listOf("Film"), listOf("Season"), listOf("Actor"))
				requests shouldBe 13
			}
		}

		test("nothing marked is told apart from a server that does not answer") {
			favorites { model ->
				model.onResumed()
				runCurrent()
				model.state.value.rows.shouldNotBeNull().shouldBeEmpty()
				model.state.value.unreachable shouldBe false
			}
			favorites { model ->
				answers[BaseItemKind.MOVIE] = { error("offline") }
				model.onResumed()
				runCurrent()
				model.state.value.unreachable shouldBe true
				answers[BaseItemKind.MOVIE] = { listOf(item("Film")) }
				advanceTimeBy(FavoritesViewModel.RETRY_DELAYS_MS.first() + 1)
				names(model) shouldBe listOf(listOf("Film"))
				model.state.value.unreachable shouldBe false
			}
		}

		test("the next visit loads anew, keeps unchanged cards and what a failed kind had") {
			favorites { model ->
				val film = item("Film")
				answers[BaseItemKind.MOVIE] = { listOf(film) }
				answers[BaseItemKind.SERIES] = { listOf(item("Show", BaseItemKind.SERIES)) }
				model.onResumed()
				runCurrent()
				val card = model.state.value.rows!!.first().entries.single()
				model.onPaused()
				answers[BaseItemKind.MOVIE] = { listOf(item("New"), film) }
				answers[BaseItemKind.SERIES] = { error("offline") }
				model.onResumed()
				runCurrent()
				names(model) shouldBe listOf(listOf("New", "Film"), listOf("Show"))
				model.state.value.rows!!.first().entries.last() shouldBeSameInstanceAs card
				// Nothing is asked again behind another screen
				model.onPaused()
				runCurrent()
				val before = requests
				advanceTimeBy(120_000)
				requests shouldBe before
			}
		}

		test("only the kinds that failed are asked again") {
			favorites { model ->
				answers[BaseItemKind.MOVIE] = { error("offline") }
				answers[BaseItemKind.SERIES] = { throw InvalidStatusException(403) }
				model.onResumed()
				runCurrent()
				requests shouldBe 13
				advanceTimeBy(FavoritesViewModel.RETRY_DELAYS_MS.first() + 1)
				requests shouldBe 14
			}
		}

		test("a heart taken away while the page still loads does not come back") {
			val film = item("Film")
			var favorite = true
			favorites(duration = 1_000) { model ->
				answers[BaseItemKind.MOVIE] = { if (favorite) listOf(film) else emptyList() }
				model.onResumed()
				advanceTimeBy(1_001)
				names(model) shouldBe listOf(listOf("Film"))
				model.onPaused()
				model.onResumed()
				advanceTimeBy(500)
				favorite = false
				items[film.id] = { film.copy(userData = userData(favorite = false, played = false)) }
				model.onItemChanged(film.id)
				advanceTimeBy(5_000)
				names(model) shouldBe emptyList()
			}
		}

		test("without the heart a title leaves the page, a failed refresh changes nothing") {
			favorites { model ->
				val film = item("Film")
				answers[BaseItemKind.MOVIE] = { listOf(film, item("Other")) }
				model.onResumed()
				runCurrent()
				items[film.id] = { error("offline") }
				model.onItemChanged(film.id)
				runCurrent()
				names(model) shouldBe listOf(listOf("Film", "Other"))
				items[film.id] = { film.copy(userData = userData(favorite = false, played = false)) }
				model.onItemChanged(film.id)
				runCurrent()
				names(model) shouldBe listOf(listOf("Other"))
			}
		}
	}

	context("search") {
		var refresh = DataRefreshService()
		val searches = mutableListOf<String>()
		var answer: (String, BaseItemKind) -> Result<List<BaseItemDto>> = { _, _ -> Result.success(emptyList()) }
		val items = mutableMapOf<UUID, () -> BaseItemDto>()
		fun names(model: SearchViewModel) = model.results.value.rows.map { row -> row.entries.map { it.row.baseItem?.name } }

		fun search(duration: Long = 0, block: suspend TestScope.(SearchViewModel) -> Unit) {
			searches.clear()
			refresh = DataRefreshService()
			answer = { query, kind -> Result.success(if (kind == BaseItemKind.MOVIE) listOf(item(query)) else emptyList()) }
			screen({
				SearchViewModel(
					searchRepository = object : SearchRepository {
						override suspend fun search(searchTerm: String, itemTypes: Collection<BaseItemKind>): Result<List<BaseItemDto>> {
							if (BaseItemKind.MOVIE in itemTypes) searches += searchTerm
							delay(duration)
							return answer(searchTerm, itemTypes.first())
						}
					},
					itemLoader = { items.getValue(it)() },
					history = SearchHistory(mockk(relaxed = true)) { null },
					refresh = refresh,
					workContext = StandardTestDispatcher(testScheduler),
				).also { it.setFactory(GroupCards); runCurrent() }
			}, block)
		}

		test("typing searches once after the pause, the same text not again, no text empties the results") {
			search { model ->
				listOf("a", "al", "ali ").forEach { model.searchDebounced(it); advanceTimeBy(300) }
				searches.shouldBeEmpty()
				advanceTimeBy(301)
				searches shouldBe listOf("ali")
				names(model) shouldBe listOf(listOf("ali"))
				model.searchDebounced("ali") shouldBe false
				model.searchDebounced(" ") shouldBe true
				runCurrent()
				names(model).shouldBeEmpty()
				model.results.value.query shouldBe ""
			}
		}

		test("submitting during the pause searches at once, only once") {
			search { model ->
				model.searchDebounced("ali")
				model.searchImmediately("ali")
				runCurrent()
				names(model) shouldBe listOf(listOf("ali"))
				advanceTimeBy(5_000)
				searches shouldBe listOf("ali")
			}
		}

		test("submitting while the search runs does not start it over") {
			search(duration = 1_000) { model ->
				model.searchDebounced("ali")
				advanceTimeBy(700)
				searches shouldBe listOf("ali")
				model.searchImmediately("ali") shouldBe false
				advanceTimeBy(1_000)
				searches shouldBe listOf("ali")
				names(model) shouldBe listOf(listOf("ali"))
			}
		}

		test("every search starts at the top: new generation and keys, a changed item keeps them") {
			search { model ->
				model.searchImmediately("one")
				runCurrent()
				val first = model.results.value
				model.searchImmediately("two")
				runCurrent()
				val second = model.results.value
				(second.generation > first.generation) shouldBe true
				(second.rows.single().key != first.rows.single().key) shouldBe true
				val found = second.rows.single().entries.single().row.baseItem!!
				items[found.id] = { found.copy(name = "changed") }
				model.onItemChanged(found.id)
				runCurrent()
				names(model) shouldBe listOf(listOf("changed"))
				model.results.value.generation shouldBe second.generation
				items[found.id] = { throw InvalidStatusException(404) }
				model.onItemChanged(found.id)
				runCurrent()
				names(model).shouldBeEmpty()
			}
		}

		test("a server that does not answer is told apart and can be asked again") {
			search { model ->
				val works = answer
				answer = { _, _ -> Result.failure(IllegalStateException("offline")) }
				model.searchImmediately("ali")
				runCurrent()
				model.results.value.failed shouldBe true
				answer = works
				model.searchImmediately("ali") shouldBe true
				runCurrent()
				model.results.value.failed shouldBe false
				names(model) shouldBe listOf(listOf("ali"))
			}
		}

		test("back on the screen a watched title shows its new state in place, without a change nothing is asked") {
			search { model ->
				model.searchImmediately("ali")
				runCurrent()
				val before = model.results.value
				model.onResumed()
				runCurrent()
				searches shouldBe listOf("ali")

				val watched = item("watched")
				refresh.userDataChanged(listOf(watched.id), Instant.now().plusSeconds(1))
				answer = { _, _ -> Result.failure(IllegalStateException("offline")) }
				model.onResumed()
				runCurrent()
				names(model) shouldBe listOf(listOf("ali"))
				answer = { _, kind -> Result.success(if (kind == BaseItemKind.MOVIE) listOf(watched) else emptyList()) }
				model.onResumed()
				runCurrent()
				names(model) shouldBe listOf(listOf("watched"))
				model.results.value.generation shouldBe before.generation
			}
		}

		test("a title watched elsewhere while the results are shown gets its new state, not behind another screen") {
			search { model ->
				val film = item("ali")
				answer = { _, kind -> Result.success(if (kind == BaseItemKind.MOVIE) listOf(film) else emptyList()) }
				model.onResumed()
				model.searchImmediately("ali")
				runCurrent()
				answer = { _, kind -> Result.success(if (kind == BaseItemKind.MOVIE) listOf(film.copy(name = "watched")) else emptyList()) }
				// Another title: nothing to do
				refresh.userDataChanged(listOf(UUID.randomUUID()), Instant.now().plusSeconds(1))
				advanceTimeBy(2_000)
				searches shouldBe listOf("ali")
				refresh.userDataChanged(listOf(film.id), Instant.now().plusSeconds(1))
				advanceTimeBy(2_000)
				names(model) shouldBe listOf(listOf("watched"))

				searches.clear()
				model.onPaused()
				refresh.userDataChanged(listOf(film.id), Instant.now().plusSeconds(60))
				advanceTimeBy(2_000)
				searches shouldBe emptyList()
			}
		}

		test("a deleted item goes, the backdrop follows the focus once it rests") {
			search { model ->
				model.searchImmediately("ali")
				runCurrent()
				val row = model.results.value.rows.single()
				val card = row.entries.single()
				model.selector.onFocused(row.key, card.model.key)
				advanceTimeBy(SELECTION_SETTLE_MS / 2)
				model.selector.selection.value.shouldBeNull()
				advanceTimeBy(SELECTION_SETTLE_MS)
				model.selector.selection.value?.entry shouldBeSameInstanceAs card
				model.onItemDeleted(card.model.itemId!!)
				runCurrent()
				names(model).shouldBeEmpty()
			}
		}
	}
})
