package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import org.jellyfin.androidtv.ui.tv.focus.AnchorKeys
import org.jellyfin.androidtv.ui.tv.focus.AnchorTarget
import org.jellyfin.androidtv.ui.tv.focus.FocusAnchor
import org.jellyfin.androidtv.ui.tv.focus.FocusAnchors
import org.jellyfin.androidtv.ui.tv.focus.FocusMemories
import org.jellyfin.androidtv.ui.tv.focus.FocusMemory
import org.jellyfin.androidtv.ui.tv.focus.ScrollPosition
import org.jellyfin.androidtv.ui.tv.focus.TvFocusViewModel
import org.jellyfin.androidtv.ui.tv.focus.anchorKeys

class FocusAnchorTests : FunSpec({
	fun keys(vararg keys: String) = keys.toList().anchorKeys { it }

	test("the anchor's key is found where it is now") {
		FocusAnchors.resolve(FocusAnchor("c", 2), keys("a", "b", "c", "d")) shouldBe AnchorTarget.Item(2, "c")
		// Two items were added before it
		FocusAnchors.resolve(FocusAnchor("c", 2), keys("x", "y", "a", "b", "c", "d")) shouldBe AnchorTarget.Item(4, "c")
		// It moved to the front (watched again in a resume row)
		FocusAnchors.resolve(FocusAnchor("c", 2), keys("c", "a", "b", "d")) shouldBe AnchorTarget.Item(0, "c")
	}

	test("a key that is gone falls back to the item now at the anchor's index") {
		FocusAnchors.resolve(FocusAnchor("c", 2), keys("a", "b", "d", "e")) shouldBe AnchorTarget.Item(2, "d")
	}

	test("a key that is gone in a shorter list falls back to the last item") {
		FocusAnchors.resolve(FocusAnchor("e", 4), keys("a", "b", "c")) shouldBe AnchorTarget.Item(2, "c")
		FocusAnchors.resolve(FocusAnchor("x", -3), keys("a", "b")) shouldBe AnchorTarget.Item(0, "a")
	}

	test("without an anchor the first item gets the focus") {
		FocusAnchors.resolve(null, keys("a", "b")) shouldBe AnchorTarget.Item(0, "a")
	}

	test("an empty list hands the focus to the fixed replacement") {
		FocusAnchors.resolve(FocusAnchor("a", 0), AnchorKeys.Empty) shouldBe AnchorTarget.Fallback
		FocusAnchors.resolve(null, keys()) shouldBe AnchorTarget.Fallback
	}

	test("keys are searched outward from the hint and not found if missing") {
		val list = keys("a", "b", "c", "d", "e")
		FocusAnchors.indexOf(list, "a", hint = 4) shouldBe 0
		FocusAnchors.indexOf(list, "e", hint = 0) shouldBe 4
		FocusAnchors.indexOf(list, "c", hint = 99) shouldBe 2
		FocusAnchors.indexOf(list, "z", hint = 2) shouldBe -1
		FocusAnchors.indexOf(AnchorKeys.Empty, "a", hint = 0) shouldBe -1
	}

	test("the nearest placed item is chosen, the earlier one of two equally near") {
		val placed = listOf(10, 11, 12, 13)
		FocusAnchors.nearest(11, placed.size) { placed[it] } shouldBe 1
		FocusAnchors.nearest(40, placed.size) { placed[it] } shouldBe 3
		FocusAnchors.nearest(0, placed.size) { placed[it] } shouldBe 0
		val gap = listOf(4, 8)
		FocusAnchors.nearest(6, gap.size) { gap[it] } shouldBe 0
		FocusAnchors.nearest(5, 0) { 0 } shouldBe -1
	}

	test("a memory keeps the anchor and the position until it is cleared") {
		val memory = FocusMemory()
		memory.anchor shouldBe null
		memory.position shouldBe ScrollPosition(0, 0)

		memory.anchor = FocusAnchor("c", 2)
		memory.position = ScrollPosition(1, 37)
		memory.anchor shouldBe FocusAnchor("c", 2)
		memory.position shouldBe ScrollPosition(1, 37)

		memory.clear()
		memory.anchor shouldBe null
		memory.position shouldBe ScrollPosition(0, 0)
	}

	test("a list starts at the saved position while the remembered item did not move") {
		val memory = FocusMemory().apply {
			anchor = FocusAnchor("c", 2)
			position = ScrollPosition(1, 20)
		}
		memory.initialPosition(keys("a", "b", "c", "d")) shouldBe ScrollPosition(1, 20)
		// Gone: the item at its index takes its place, so nothing moves
		memory.initialPosition(keys("a", "b", "x", "d")) shouldBe ScrollPosition(1, 20)
		// The list is not there yet: the saved position as it is
		memory.initialPosition(AnchorKeys.Empty) shouldBe ScrollPosition(1, 20)
	}

	test("a list starts moved along with the remembered item") {
		val memory = FocusMemory().apply {
			anchor = FocusAnchor("c", 2)
			position = ScrollPosition(1, 20)
		}
		memory.initialPosition(keys("x", "y", "a", "b", "c")) shouldBe ScrollPosition(3, 20)
		memory.initialPosition(keys("c", "a", "b")) shouldBe ScrollPosition(0, 20)
	}

	test("items arriving in front while the list is shown do not move it twice") {
		// "c" got the focus at 5 with the first visible card at 4; three items came in front while the row was shown,
		// so the lazy row followed its first visible card to 7 before the position was saved
		val memory = FocusMemory().apply { anchor = FocusAnchor("c", 5) }
		val refreshed = keys("n1", "n2", "n3", "a", "b", "p", "q", "r", "c", "d")
		memory.savePosition(ScrollPosition(7, 12), refreshed)
		memory.anchor shouldBe FocusAnchor("c", 8)
		memory.initialPosition(refreshed) shouldBe ScrollPosition(7, 12)
		// Further changes after saving still move it along
		memory.initialPosition(keys("m", "n1", "n2", "n3", "a", "b", "p", "q", "r", "c", "d")) shouldBe ScrollPosition(8, 12)
	}

	test("saving keeps the anchor's index when its key is gone or there is no anchor") {
		val memory = FocusMemory().apply { anchor = FocusAnchor("c", 2) }
		memory.savePosition(ScrollPosition(1, 0), keys("a", "b", "x"))
		memory.anchor shouldBe FocusAnchor("c", 2)
		memory.position shouldBe ScrollPosition(1, 0)

		val empty = FocusMemory()
		empty.savePosition(ScrollPosition(3, 4), keys("a", "b"))
		empty.anchor shouldBe null
		empty.position shouldBe ScrollPosition(3, 4)
	}

	test("without an anchor a list starts at the saved position") {
		val memory = FocusMemory().apply { position = ScrollPosition(5, 3) }
		memory.initialPosition(keys("a", "b")) shouldBe ScrollPosition(5, 3)
	}

	test("the remembered item's index follows rows that came or went while the view was away") {
		val memory = FocusMemory().apply { anchor = FocusAnchor("resume", 0) }
		memory.focusedIndex(keys("resume", "next")) shouldBe 0
		// Two recently added rows arrived on top while a details page was open
		memory.focusedIndex(keys("latest-1", "latest-2", "resume", "next")) shouldBe 2
		// A row above went away
		FocusMemory().apply { anchor = FocusAnchor("next", 2) }.focusedIndex(keys("resume", "next")) shouldBe 1
		// The row itself is gone: the one now at its place
		FocusMemory().apply { anchor = FocusAnchor("gone", 1) }.focusedIndex(keys("resume", "next")) shouldBe 1
	}

	test("without a remembered item or in an empty list no index is selected") {
		FocusMemory().focusedIndex(keys("a", "b")) shouldBe -1
		FocusMemory().apply { anchor = FocusAnchor("a", 0) }.focusedIndex(AnchorKeys.Empty) shouldBe -1
	}

	test("each row has its own memory, the same one every time") {
		val memories = FocusMemories()
		val first = memories["row-0"]
		first.anchor = FocusAnchor("a", 0)
		memories["row-0"] shouldBeSameInstanceAs first
		memories["row-1"].anchor shouldBe null
		memories.size shouldBe 2
	}

	test("the screen's view model holds the list and the rows") {
		val viewModel = TvFocusViewModel()
		viewModel.list.anchor = FocusAnchor("row-2", 2)
		viewModel.rows["row-2"].position = ScrollPosition(4, 0)
		viewModel.list.anchor shouldBe FocusAnchor("row-2", 2)
		viewModel.rows["row-2"].position shouldBe ScrollPosition(4, 0)
	}
})
