package org.jellyfin.androidtv.ui.tv

import android.view.KeyEvent
import androidx.compose.ui.focus.FocusDirection
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.tv.library.PendingStep
import org.jellyfin.androidtv.ui.tv.library.chipsLeadToRail
import org.jellyfin.androidtv.ui.tv.library.counterText
import org.jellyfin.androidtv.ui.tv.library.gridEdge
import org.jellyfin.androidtv.ui.tv.library.hasNextInLine
import org.jellyfin.androidtv.ui.tv.library.pendingStep
import org.jellyfin.androidtv.ui.tv.library.railEntry

private const val UP = KeyEvent.KEYCODE_DPAD_UP
private const val DOWN = KeyEvent.KEYCODE_DPAD_DOWN
private const val LEFT = KeyEvent.KEYCODE_DPAD_LEFT
private const val RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT

/**
 * Edges of the library grid. Items run line by line: in a vertical grid with 4 columns index 5 is row 1, column 1; in
 * a horizontal grid with 3 rows index 5 is column 1, row 2. The lists here have 10 items.
 */
class GridEdgeTests : FunSpec({
	context("vertical grid, 4 columns, 10 items (rows 0-3, 4-7, 8-9)") {
		fun edge(key: Int, index: Int) = gridEdge(key, index, size = 10, lines = 4, vertical = true)

		test("left stays in the first column only") {
			edge(LEFT, 0) shouldBe true
			edge(LEFT, 4) shouldBe true
			edge(LEFT, 8) shouldBe true
			edge(LEFT, 5) shouldBe false
			edge(LEFT, 9) shouldBe false
		}

		test("down stays where the own column has no card below") {
			edge(DOWN, 8) shouldBe true
			edge(DOWN, 9) shouldBe true
			// Row 1 has a row below, but not in columns 2 and 3: the focus stays instead of moving diagonally to card 9
			edge(DOWN, 6) shouldBe true
			edge(DOWN, 7) shouldBe true
			edge(DOWN, 5) shouldBe false
			edge(DOWN, 4) shouldBe false
			edge(DOWN, 0) shouldBe false
		}

		test("up to the chips and right to the letter bar are never stopped") {
			for (index in 0 until 10) {
				edge(UP, index) shouldBe false
				edge(RIGHT, index) shouldBe false
			}
		}
	}

	context("horizontal grid, 3 rows, 10 items (columns 0-2, 3-5, 6-8, 9)") {
		fun edge(key: Int, index: Int) = gridEdge(key, index, size = 10, lines = 3, vertical = false)

		test("left stays in the first column only") {
			edge(LEFT, 0) shouldBe true
			edge(LEFT, 2) shouldBe true
			edge(LEFT, 3) shouldBe false
		}

		test("down stays in the bottom row and on the last card") {
			edge(DOWN, 2) shouldBe true
			edge(DOWN, 5) shouldBe true
			edge(DOWN, 9) shouldBe true
			edge(DOWN, 0) shouldBe false
			edge(DOWN, 7) shouldBe false
		}

		test("right stays where the own row has no card further right instead of jumping into the letter bar") {
			edge(RIGHT, 9) shouldBe true
			// Column 3 only has row 0: rows 1 and 2 of column 2 stay instead of moving diagonally up to card 9
			edge(RIGHT, 7) shouldBe true
			edge(RIGHT, 8) shouldBe true
			edge(RIGHT, 6) shouldBe false
			edge(RIGHT, 5) shouldBe false
			edge(RIGHT, 0) shouldBe false
		}

		test("a full last column stops right in every row") {
			for (index in 6..8) gridEdge(RIGHT, index, size = 9, lines = 3, vertical = false) shouldBe true
			gridEdge(RIGHT, 5, size = 9, lines = 3, vertical = false) shouldBe false
		}

		test("up to the chips is never stopped") {
			for (index in 0 until 10) edge(UP, index) shouldBe false
		}
	}

	test("nothing focused or nothing loaded stops nothing") {
		for (key in listOf(UP, DOWN, LEFT, RIGHT)) {
			gridEdge(key, -1, size = 10, lines = 3, vertical = false) shouldBe false
			gridEdge(key, 0, size = 0, lines = 3, vertical = true) shouldBe false
		}
	}

	test("a single line grid") {
		gridEdge(RIGHT, 4, size = 5, lines = 1, vertical = false) shouldBe true
		gridEdge(RIGHT, 3, size = 5, lines = 1, vertical = false) shouldBe false
		gridEdge(DOWN, 2, size = 5, lines = 1, vertical = false) shouldBe true
		gridEdge(DOWN, 4, size = 5, lines = 1, vertical = true) shouldBe true
		gridEdge(DOWN, 3, size = 5, lines = 1, vertical = true) shouldBe false
	}

	context("a step at the end while the next page loads") {
		test("down in the last row of a vertical grid waits for the next page") {
			pendingStep(DOWN, 9, size = 10, lines = 4, vertical = true, moreComing = true) shouldBe true
			pendingStep(DOWN, 8, size = 10, lines = 4, vertical = true, moreComing = true) shouldBe true
		}

		test("right in the last column of a horizontal grid waits for the next page") {
			pendingStep(RIGHT, 9, size = 10, lines = 3, vertical = false, moreComing = true) shouldBe true
		}

		test("a partly filled last line: the step waits in the own column (row) instead of moving diagonally") {
			// 11 columns, a page of 100: card 95 (row 8, column 7) has nothing below until the next page is there
			pendingStep(DOWN, 95, size = 100, lines = 11, vertical = true, moreComing = true) shouldBe true
			pendingStep(DOWN, 88, size = 100, lines = 11, vertical = true, moreComing = true) shouldBe false
			pendingStep(DOWN, 6, size = 10, lines = 4, vertical = true, moreComing = true) shouldBe true
			pendingStep(DOWN, 7, size = 10, lines = 4, vertical = true, moreComing = true) shouldBe true
			// 3 rows, a page of 100: card 97 (column 32, row 1) has nothing to its right yet
			pendingStep(RIGHT, 97, size = 100, lines = 3, vertical = false, moreComing = true) shouldBe true
			pendingStep(RIGHT, 98, size = 100, lines = 3, vertical = false, moreComing = true) shouldBe true
			pendingStep(RIGHT, 96, size = 100, lines = 3, vertical = false, moreComing = true) shouldBe false
			pendingStep(RIGHT, 7, size = 10, lines = 3, vertical = false, moreComing = true) shouldBe true
			pendingStep(RIGHT, 8, size = 10, lines = 3, vertical = false, moreComing = true) shouldBe true
		}

		test("the kept step only moves once the own column (row) reaches on") {
			// After the next page card 95 has card 106 below it; a short last page of 3 doesn't reach it
			hasNextInLine(95, size = 200, lines = 11) shouldBe true
			hasNextInLine(95, size = 106, lines = 11) shouldBe false
			hasNextInLine(95, size = 107, lines = 11) shouldBe true
			hasNextInLine(97, size = 103, lines = 3) shouldBe true
			hasNextInLine(97, size = 100, lines = 3) shouldBe false
			hasNextInLine(-1, size = 100, lines = 3) shouldBe false
		}

		test("only towards the end, from the last line, and only while more is coming") {
			pendingStep(DOWN, 9, size = 10, lines = 4, vertical = true, moreComing = false) shouldBe false
			pendingStep(DOWN, 5, size = 10, lines = 4, vertical = true, moreComing = true) shouldBe false
			pendingStep(DOWN, 3, size = 10, lines = 4, vertical = true, moreComing = true) shouldBe false
			pendingStep(LEFT, 8, size = 10, lines = 4, vertical = true, moreComing = true) shouldBe false
			pendingStep(RIGHT, 9, size = 10, lines = 4, vertical = true, moreComing = true) shouldBe false
			// Down in the bottom row of a horizontal grid goes nowhere, also later
			pendingStep(DOWN, 9, size = 10, lines = 3, vertical = false, moreComing = true) shouldBe false
			pendingStep(RIGHT, 6, size = 10, lines = 3, vertical = false, moreComing = true) shouldBe false
			pendingStep(RIGHT, -1, size = 10, lines = 3, vertical = false, moreComing = true) shouldBe false
		}

		test("the kept step is taken once, after more items came for the same query") {
			val step = PendingStep()
			step.keep(generation = 2, index = 99, size = 100, keyCode = DOWN)
			// The page is not there yet
			step.take(generation = 2, size = 100) shouldBe null
			step.take(generation = 2, size = 200) shouldBe FocusDirection.Down
			step.index shouldBe 99
			// Only once
			step.take(generation = 2, size = 200) shouldBe null
		}

		test("right moves right") {
			val step = PendingStep()
			step.keep(generation = 1, index = 98, size = 100, keyCode = RIGHT)
			step.take(generation = 1, size = 150) shouldBe FocusDirection.Right
		}

		test("a new query or another key drops it") {
			val step = PendingStep()
			step.keep(generation = 1, index = 99, size = 100, keyCode = DOWN)
			step.take(generation = 2, size = 100) shouldBe null
			step.take(generation = 1, size = 200) shouldBe null

			step.keep(generation = 1, index = 99, size = 100, keyCode = DOWN)
			step.clear()
			step.take(generation = 1, size = 200) shouldBe null
		}
	}

	context("counter at the bottom right") {
		test("counts the focused card") {
			counterText(focusedIndex = 0, total = 703) shouldBe "1 | 703"
			counterText(focusedIndex = 41, total = 703) shouldBe "42 | 703"
		}

		test("without a focused card it shows the first one, or 0 | 0 when nothing was found") {
			counterText(focusedIndex = -1, total = 703) shouldBe "1 | 703"
			counterText(focusedIndex = -1, total = 0) shouldBe "0 | 0"
		}

		test("nothing while the total is unknown (first page loading)") {
			counterText(focusedIndex = -1, total = -1) shouldBe null
			counterText(focusedIndex = 3, total = -1) shouldBe null
		}
	}

	context("way into the letter bar") {
		test("right from the last chip leads into the bar only in a horizontal grid that shows it") {
			// The cards keep right at the end and down in the bottom row, so the chips are the way in
			chipsLeadToRail(vertical = false, letters = true) shouldBe true
			// The last column leads there
			chipsLeadToRail(vertical = true, letters = true) shouldBe false
			chipsLeadToRail(vertical = false, letters = false) shouldBe false
			chipsLeadToRail(vertical = true, letters = false) shouldBe false
		}

		test("the focus enters on the active letter, on # without one") {
			val letters = listOf("#", "A", "B", "C")
			railEntry(letters, active = "B") shouldBe 2
			railEntry(letters, active = null) shouldBe 0
			railEntry(letters, active = "#") shouldBe 0
			// A letter the bar doesn't have
			railEntry(letters, active = "Ä") shouldBe 0
		}
	}
})
