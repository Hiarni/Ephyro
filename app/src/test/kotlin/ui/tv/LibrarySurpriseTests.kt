package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.jellyfin.androidtv.ui.browsing.SortOption
import org.jellyfin.androidtv.ui.tv.library.LibraryQueryState
import org.jellyfin.androidtv.ui.tv.library.SurprisePicker
import org.jellyfin.androidtv.ui.tv.library.offersSurprise
import org.jellyfin.androidtv.ui.tv.library.surpriseRequest
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder

class LibrarySurpriseTests : FunSpec({
	val byName = LibraryQueryState(SortOption(0, ItemSortBy.SORT_NAME, SortOrder.ASCENDING))
	val films = detailItem(BaseItemKind.COLLECTION_FOLDER).copy(collectionType = CollectionType.MOVIES)
	val movies = List(5) { detailItem(BaseItemKind.MOVIE, "Film $it") }

	test("only film libraries have it") {
		offersSurprise(films) shouldBe true
		offersSurprise(films.copy(collectionType = CollectionType.TVSHOWS)) shouldBe false
		offersSurprise(films.copy(collectionType = null)) shouldBe false
	}

	test("the filters of the library count, and always unwatched films only") {
		val request = surpriseRequest(films, byName.copy(genre = "Drama", letter = "G", favorites = true))
		request.parentId shouldBe films.id
		request.genres shouldBe setOf("Drama")
		request.nameStartsWith shouldBe "G"
		request.filters shouldBe setOf(ItemFilter.IS_FAVORITE, ItemFilter.IS_UNPLAYED)
		request.sortBy shouldBe setOf(ItemSortBy.RANDOM)
		request.includeItemTypes shouldBe setOf(BaseItemKind.MOVIE)
	}

	test("no film comes twice before all were there, and never twice in a row") {
		val picker = SurprisePicker { movies.shuffled() }
		List(5) { picker.next(byName)!!.id } shouldContainExactlyInAnyOrder movies.map { it.id }
		var last = picker.next(byName)!!.id
		repeat(30) {
			val next = picker.next(byName)!!.id
			next shouldNotBe last
			last = next
		}
	}

	test("opened anew it asks the server again, without the films already shown") {
		var asked = 0
		val picker = SurprisePicker { movies.also { asked++ } }
		picker.next(byName)?.id shouldBe movies[0].id
		picker.reset()
		picker.next(byName)?.id shouldBe movies[1].id
		asked shouldBe 2
	}

	test("a sample of shown films only does not start over while there are others") {
		val many = List(21) { detailItem(BaseItemKind.MOVIE, "Film $it") }
		val answers = ArrayDeque(listOf(many.take(20), many.take(20), many.drop(1)))
		val picker = SurprisePicker { answers.removeFirst() }
		repeat(20) { picker.next(byName) }
		picker.next(byName)?.id shouldBe many.last().id
	}

	test("other filters start over, a single film comes again, none is null") {
		val picker = SurprisePicker { query -> if (query.genre == null) movies.take(1) else emptyList() }
		picker.next(byName)?.id shouldBe movies[0].id
		picker.next(byName)?.id shouldBe movies[0].id
		picker.next(byName.copy(genre = "Drama")) shouldBe null
	}
})
