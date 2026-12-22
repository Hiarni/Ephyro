package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.tv.library.LinePrefetch

class LinePrefetchTests : FunSpec({
	fun wanted(first: Int, last: Int, forward: Boolean, lastLineOfGrid: Int = 63) =
		LinePrefetch.wantedLines(first, last, forward, ahead = 2, behind = 1, lastLineOfGrid = lastLineOfGrid)

	test("moving down builds the next two lines below first, then one above") {
		wanted(7, 11, forward = true) shouldBe listOf(12, 13, 6)
	}

	test("moving up builds the next two lines above first, then one below") {
		wanted(7, 11, forward = false) shouldBe listOf(6, 5, 12)
	}

	test("at the end of the grid the lines above come first") {
		wanted(59, 63, forward = true) shouldBe listOf(58, 57)
		wanted(58, 62, forward = true) shouldBe listOf(63, 57)
	}

	test("at the top the lines below come first, also when the last move was upwards") {
		wanted(0, 4, forward = false) shouldBe listOf(5, 6)
		wanted(1, 5, forward = false) shouldBe listOf(0, 6)
	}

	test("a grid that fits on the screen builds nothing") {
		wanted(0, 3, forward = true, lastLineOfGrid = 3).shouldBeEmpty()
	}
})
