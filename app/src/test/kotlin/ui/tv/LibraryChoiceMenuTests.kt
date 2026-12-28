package org.jellyfin.androidtv.ui.tv

import android.view.KeyEvent
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.browsing.SortOption
import org.jellyfin.androidtv.ui.tv.library.LibraryChoice
import org.jellyfin.androidtv.ui.tv.library.LibraryChoiceKeys
import org.jellyfin.androidtv.ui.tv.library.LibraryChoicePlacement
import org.jellyfin.androidtv.ui.tv.library.LibraryGenreOffer
import org.jellyfin.androidtv.ui.tv.library.firstChoiceInView
import org.jellyfin.androidtv.ui.tv.library.genreAt
import org.jellyfin.androidtv.ui.tv.library.genreMenuEntries
import org.jellyfin.androidtv.ui.tv.library.genreNames
import org.jellyfin.androidtv.ui.tv.library.initialChoiceIndex
import org.jellyfin.androidtv.ui.tv.library.letterFilterFor
import org.jellyfin.androidtv.ui.tv.library.letterPickerLetters
import org.jellyfin.androidtv.ui.tv.library.libraryGenreOffer
import org.jellyfin.androidtv.ui.tv.library.sortMenuEntries
import org.jellyfin.androidtv.ui.tv.library.widestChoiceCandidates
import org.jellyfin.androidtv.ui.tv.menu.ItemMenuKey
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchor
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import java.util.UUID
import org.jellyfin.sdk.model.api.SortOrder

class LibraryChoiceMenuTests : FunSpec({
	val movieSort = SortOption.forCollectionType(CollectionType.MOVIES)
	val sortName: (SortOption) -> String = { it.value.serialName }
	val sortBy = { field: ItemSortBy -> SortOption(R.string.lbl_name, field, SortOrder.ASCENDING) }
	val down = KeyEvent.ACTION_DOWN
	val up = KeyEvent.ACTION_UP

	test("the sort menu lists the options in menu order with the active one checked") {
		val entries = sortMenuEntries(movieSort, sortBy(ItemSortBy.PREMIERE_DATE), sortName)
		entries.map { it.label } shouldBe movieSort.map { it.value.serialName }
		entries.filter { it.checked }.map { it.label } shouldBe listOf(ItemSortBy.PREMIERE_DATE.serialName)
	}

	test("the active option shows its present direction, the others the one they start with") {
		val entries = sortMenuEntries(movieSort, movieSort.first().reversed(), sortName) { it.order.name }
		entries.first() shouldBe LibraryChoice(ItemSortBy.SORT_NAME.serialName, true, SortOrder.DESCENDING.name)
		entries[1].detail shouldBe SortOrder.DESCENDING.name
		entries.last().detail shouldBe SortOrder.ASCENDING.name
	}

	test("a sort field the menu does not offer checks Name") {
		sortMenuEntries(movieSort, sortBy(ItemSortBy.ALBUM), sortName).single { it.checked }.label shouldBe ItemSortBy.SORT_NAME.serialName
		sortMenuEntries(movieSort, null, sortName).single { it.checked }.label shouldBe ItemSortBy.SORT_NAME.serialName
	}

	test("the genre menu has All genres first, checked without a genre") {
		val entries = genreMenuEntries(listOf("Action", "Drama"), null, "All genres")
		entries shouldBe listOf(
			LibraryChoice("All genres", true),
			LibraryChoice("Action", false),
			LibraryChoice("Drama", false),
		)
	}

	test("the genre menu checks the active genre and nothing when it left the library") {
		genreMenuEntries(listOf("Action", "Drama"), "Drama", "All genres").map { it.checked } shouldBe listOf(false, false, true)
		genreMenuEntries(listOf("Action", "Drama"), "Western", "All genres").map { it.checked } shouldBe listOf(false, false, false)
	}

	test("a pick in the genre menu names the genre, All genres none") {
		val genres = listOf("Action", "Drama")
		genreAt(genres, 0) shouldBe null
		genreAt(genres, 1) shouldBe "Action"
		genreAt(genres, 2) shouldBe "Drama"
		genreAt(genres, 3) shouldBe null
	}

	test("the menu opens with the focus on the checked entry, else on the first") {
		initialChoiceIndex(sortMenuEntries(movieSort, sortBy(ItemSortBy.DATE_PLAYED), sortName)) shouldBe
			movieSort.indexOfFirst { it.value == ItemSortBy.DATE_PLAYED }
		initialChoiceIndex(genreMenuEntries(listOf("Action", "Drama"), "Drama", "All")) shouldBe 2
		initialChoiceIndex(genreMenuEntries(listOf("Action"), "Western", "All")) shouldBe 0
		initialChoiceIndex(emptyList()) shouldBe 0
	}

	test("a long menu opens with the active entry and two above it in view") {
		firstChoiceInView(initial = 0) shouldBe 0
		firstChoiceInView(initial = 1) shouldBe 0
		firstChoiceInView(initial = 500) shouldBe 498
	}

	test("the menu width is measured from the longest labels only") {
		val entries = (1..1000).map { LibraryChoice("Genre $it", checked = false) } +
			LibraryChoice("Progressive Psychedelic Trance", checked = false) +
			LibraryChoice("Rock", checked = true)
		val candidates = widestChoiceCandidates(entries, count = 3)
		candidates shouldBe listOf("Progressive Psychedelic Trance", "Genre 1000", "Genre 100")
		widestChoiceCandidates(entries.take(2), count = 8) shouldBe listOf("Genre 1", "Genre 2")
		widestChoiceCandidates(emptyList()) shouldBe emptyList()
		widestChoiceCandidates(entries, count = 0) shouldBe emptyList()
	}

	test("up and down move inside the menu and stop at its ends") {
		val keys = LibraryChoiceKeys()
		keys.filter(KeyEvent.KEYCODE_DPAD_DOWN, down, 0, focused = 0, count = 3) shouldBe ItemMenuKey.Pass
		keys.filter(KeyEvent.KEYCODE_DPAD_UP, down, 0, focused = 1, count = 3) shouldBe ItemMenuKey.Pass
		keys.filter(KeyEvent.KEYCODE_DPAD_UP, down, 0, focused = 0, count = 3) shouldBe ItemMenuKey.Drop
		keys.filter(KeyEvent.KEYCODE_DPAD_DOWN, down, 4, focused = 2, count = 3) shouldBe ItemMenuKey.Drop
		keys.filter(KeyEvent.KEYCODE_DPAD_DOWN, up, 0, focused = 2, count = 3) shouldBe ItemMenuKey.Pass
	}

	test("left and right do nothing in the menu") {
		val keys = LibraryChoiceKeys()
		keys.filter(KeyEvent.KEYCODE_DPAD_LEFT, down, 0, focused = 1, count = 3) shouldBe ItemMenuKey.Drop
		keys.filter(KeyEvent.KEYCODE_DPAD_RIGHT, down, 0, focused = 1, count = 3) shouldBe ItemMenuKey.Drop
	}

	test("OK picks only with a press that starts in the menu") {
		val keys = LibraryChoiceKeys()
		keys.filter(KeyEvent.KEYCODE_DPAD_CENTER, down, 5, focused = 0, count = 3) shouldBe ItemMenuKey.Drop
		keys.filter(KeyEvent.KEYCODE_DPAD_CENTER, up, 0, focused = 0, count = 3) shouldBe ItemMenuKey.Drop
		keys.filter(KeyEvent.KEYCODE_DPAD_CENTER, down, 0, focused = 0, count = 3) shouldBe ItemMenuKey.Pass
		keys.filter(KeyEvent.KEYCODE_DPAD_CENTER, up, 0, focused = 0, count = 3) shouldBe ItemMenuKey.Pass
	}

	test("back and a new MENU close the menu") {
		val keys = LibraryChoiceKeys()
		keys.filter(KeyEvent.KEYCODE_BACK, down, 0, focused = 0, count = 3) shouldBe ItemMenuKey.Drop
		keys.filter(KeyEvent.KEYCODE_BACK, up, 0, focused = 0, count = 3) shouldBe ItemMenuKey.Close
		keys.filter(KeyEvent.KEYCODE_BACK, up, 0, focused = 0, count = 3) shouldBe ItemMenuKey.Drop
		keys.filter(KeyEvent.KEYCODE_MENU, down, 0, focused = 0, count = 3) shouldBe ItemMenuKey.Drop
		keys.filter(KeyEvent.KEYCODE_MENU, up, 0, focused = 0, count = 3) shouldBe ItemMenuKey.Close
	}

	test("the keys tell whether one reached the menu") {
		val keys = LibraryChoiceKeys()
		keys.touched shouldBe false
		keys.filter(KeyEvent.KEYCODE_DPAD_DOWN, down, 0, focused = 0, count = 3)
		keys.touched shouldBe true
	}

	val chipRow = TvMenuAnchor(left = 100f, top = 80f, right = 700f, bottom = 120f, zoom = 1f)
	val window = IntSize(1920, 1080)

	// The sort chip at the start of the row, the genre chip further on
	val sortChip = TvMenuAnchor(left = 100f, top = 80f, right = 210f, bottom = 120f, zoom = 1f)
	val genreChip = TvMenuAnchor(left = 420f, top = 80f, right = 540f, bottom = 120f, zoom = 1f)

	test("the menu opens below the chip that opened it, with its left edge at the chip's left edge") {
		LibraryChoicePlacement.menu(sortChip, IntSize(300, 400), window, gap = 16, margin = 48) shouldBe IntOffset(100, 136)
		LibraryChoicePlacement.menu(genreChip, IntSize(300, 400), window, gap = 16, margin = 48) shouldBe IntOffset(420, 136)
	}

	test("the menu stays inside the window: at the edge it moves inwards") {
		val atStart = sortChip.copy(left = 10f, right = 120f)
		LibraryChoicePlacement.menu(atStart, IntSize(300, 400), window, gap = 16, margin = 48).x shouldBe 48
		val atEnd = genreChip.copy(left = 1700f, right = 1820f)
		LibraryChoicePlacement.menu(atEnd, IntSize(300, 400), window, gap = 16, margin = 48).x shouldBe 1572
		LibraryChoicePlacement.menu(sortChip, IntSize(300, 1000), window, gap = 16, margin = 48).y shouldBe 48
	}

	test("right to left the menu opens below its chip with its right edge at the chip's right edge") {
		val rtl = LayoutDirection.Rtl
		val chip = sortChip.copy(left = 1710f, right = 1820f)
		LibraryChoicePlacement.menu(chip, IntSize(300, 400), window, gap = 16, margin = 48, rtl) shouldBe IntOffset(1520, 136)
		val edge = sortChip.copy(left = 1800f, right = 1910f)
		LibraryChoicePlacement.menu(edge, IntSize(300, 400), window, gap = 16, margin = 48, rtl).x shouldBe 1572
		val start = sortChip.copy(left = 10f, right = 120f)
		LibraryChoicePlacement.menu(start, IntSize(300, 400), window, gap = 16, margin = 48, rtl).x shouldBe 48
	}

	test("the menu is at most as tall as the room below the chip row, a long list scrolls") {
		LibraryChoicePlacement.maxMenuHeight(chipRow, 1080, gap = 16, margin = 48) shouldBe 896
		val low = chipRow.copy(top = 800f, bottom = 840f)
		LibraryChoicePlacement.maxMenuHeight(low, 1080, gap = 16, margin = 48) shouldBe 492
	}

	test("the letter bar opens below the chip row, centred in the window") {
		LibraryChoicePlacement.bar(chipRow, IntSize(1600, 110), window, gap = 16, margin = 48) shouldBe IntOffset(160, 136)
		LibraryChoicePlacement.bar(chipRow, IntSize(1900, 110), window, gap = 16, margin = 48).x shouldBe 48
	}

	test("the genre names leave out genres without a name") {
		genreNames { listOf(genre("Action"), genre(null), genre("Drama")) } shouldBe listOf("Action", "Drama")
	}

	test("a server error gives no genres instead of a crash") {
		genreNames { throw ApiClientException("offline") } shouldBe emptyList()
	}

	test("without genres the chip shows the note instead of an empty menu") {
		val none = libraryGenreOffer(emptyList(), null, "All genres")
		none shouldBe LibraryGenreOffer.None
		(none as LibraryGenreOffer.None).message shouldBe R.string.genre_filter_none
	}

	test("with genres the chip offers the menu, a pick names the genre") {
		val offer = libraryGenreOffer(listOf("Action", "Drama"), "Action", "All genres") as LibraryGenreOffer.Menu
		offer.entries.map { it.label } shouldBe listOf("All genres", "Action", "Drama")
		offer.entries.map { it.checked } shouldBe listOf(false, true, false)
		offer.genreFor(0) shouldBe null
		offer.genreFor(2) shouldBe "Drama"
	}

	test("the letter bar offers # and the letters A to Z") {
		letterPickerLetters("ABCDEFGHIJKLMNOPQRSTUVWXYZ") shouldBe listOf("#") + ('A'..'Z').map { it.toString() }
	}

	test("# lifts the letter filter, a letter sets it") {
		letterFilterFor("#") shouldBe null
		letterFilterFor("A") shouldBe "A"
	}

	test("left and right move along the letter bar and stop at its ends, up and down do nothing") {
		val keys = LibraryChoiceKeys(horizontal = true)
		keys.filter(KeyEvent.KEYCODE_DPAD_RIGHT, down, 0, focused = 0, count = 27) shouldBe ItemMenuKey.Pass
		keys.filter(KeyEvent.KEYCODE_DPAD_LEFT, down, 0, focused = 0, count = 27) shouldBe ItemMenuKey.Drop
		keys.filter(KeyEvent.KEYCODE_DPAD_RIGHT, down, 0, focused = 26, count = 27) shouldBe ItemMenuKey.Drop
		keys.filter(KeyEvent.KEYCODE_DPAD_UP, down, 0, focused = 3, count = 27) shouldBe ItemMenuKey.Drop
		keys.filter(KeyEvent.KEYCODE_DPAD_DOWN, down, 0, focused = 3, count = 27) shouldBe ItemMenuKey.Drop
	}

	test("right to left the letter bar starts at the right") {
		val keys = LibraryChoiceKeys(horizontal = true, rtl = true)
		keys.filter(KeyEvent.KEYCODE_DPAD_RIGHT, down, 0, focused = 0, count = 27) shouldBe ItemMenuKey.Drop
		keys.filter(KeyEvent.KEYCODE_DPAD_LEFT, down, 0, focused = 0, count = 27) shouldBe ItemMenuKey.Pass
	}
})

private fun genre(name: String?) = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.GENRE, name = name)
