package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.tv.card.CardImagePrefetchPlan
import org.jellyfin.androidtv.ui.tv.library.ImageLineReporter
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

	// The covers of the line after the built ones, loaded into the disk cache only

	fun imageLine(first: Int, last: Int, forward: Boolean, lines: Int = 5, total: Int = 320) =
		LinePrefetch.imageLineItems(first, last, forward, ahead = 2, lastLineOfGrid = (total - 1) / lines, lines, total)

	test("moving down the image line is the third line below the visible ones") {
		// Lines 7..11 visible, 12 and 13 built, 14 holds items 70..74
		imageLine(7, 11, forward = true) shouldBe 70..74
	}

	test("moving up the image line is the third line above the visible ones") {
		imageLine(7, 11, forward = false) shouldBe 20..24
	}

	test("the image line follows the number of items per line") {
		imageLine(7, 11, forward = true, lines = 3) shouldBe 42..44
		imageLine(2, 4, forward = true, lines = 11) shouldBe 77..87
		imageLine(2, 4, forward = false, lines = 11).shouldBeNull()
	}

	test("a partly loaded last line yields only its loaded items, none beyond the grid") {
		// 73 items in lines of 5: line 14 holds 70..72
		imageLine(7, 11, forward = true, total = 73) shouldBe 70..72
		imageLine(7, 12, forward = true, total = 73).shouldBeNull()
		imageLine(2, 6, forward = false).shouldBeNull()
		imageLine(3, 7, forward = false) shouldBe 0..4
	}

	test("each image line is reported once per direction") {
		val reported = mutableListOf<Pair<IntRange, Boolean>>()
		val reporter = ImageLineReporter(listener = { indices, forward -> reported += indices to forward })
		reporter.update(70..74, forward = true)
		reporter.update(70..74, forward = true)
		reporter.update(null, forward = true)
		reporter.update(75..79, forward = true)
		reporter.update(20..24, forward = false)
		reported shouldContainExactly listOf((70..74) to true, (75..79) to true, (20..24) to false)
	}

	test("a growing last line is reported again") {
		val reported = mutableListOf<IntRange>()
		val reporter = ImageLineReporter(listener = { indices, _ -> reported += indices })
		reporter.update(70..72, forward = true)
		reporter.update(70..74, forward = true)
		reported shouldContainExactly listOf(70..72, 70..74)
	}

	test("after a reset (new filter, sort or letter) the same line is reported again") {
		val reported = mutableListOf<IntRange>()
		val reporter = ImageLineReporter(listener = { indices, _ -> reported += indices })
		reporter.update(70..74, forward = true)
		reporter.reset()
		reporter.update(70..74, forward = true)
		reported shouldContainExactly listOf(70..74, 70..74)
	}

	test("a reset (new entries or screen left) is passed on, also when no next line ever comes") {
		var resets = 0
		val reporter = ImageLineReporter({ _, _ -> }, onReset = { resets++ })
		reporter.update(70..74, forward = true)
		reporter.reset()
		// The new grid fits on the screen: no image line, the old covers were cancelled by the reset alone
		reporter.update(null, forward = true)
		resets shouldBe 1
	}

	test("leaving the screen or a new query resets the image line through the prefetch") {
		var resets = 0
		val prefetch = LinePrefetch(5, onImageLine = { _, _ -> }, onImageLineReset = { resets++ })
		prefetch.reset()
		prefetch.forgetDisposed()
		resets shouldBe 2
	}

	test("without a listener nothing is reported") {
		ImageLineReporter(null).update(70..74, forward = true)
	}

	test("covers are requested once, nothing is cancelled while the direction and generation stay") {
		val plan = CardImagePrefetchPlan()
		val first = plan.next(listOf("a", "b"), generation = 1, forward = true)
		first.cancel shouldBe false
		first.load shouldContainExactly listOf("a", "b")
		val second = plan.next(listOf("b", "c"), generation = 1, forward = true)
		second.cancel shouldBe false
		second.load shouldContainExactly listOf("c")
	}

	test("a new generation cancels what still loads and requests its covers afresh") {
		val plan = CardImagePrefetchPlan()
		plan.next(listOf("a", "b"), generation = 1, forward = true)
		val step = plan.next(listOf("a", "b"), generation = 2, forward = true)
		step.cancel shouldBe true
		step.load shouldContainExactly listOf("a", "b")
	}

	test("turning round cancels what still loads") {
		val plan = CardImagePrefetchPlan()
		plan.next(listOf("a"), generation = 1, forward = true)
		val step = plan.next(listOf("x"), generation = 1, forward = false)
		step.cancel shouldBe true
		step.load shouldContainExactly listOf("x")
	}

	test("after clearing nothing is cancelled and everything requested again") {
		val plan = CardImagePrefetchPlan()
		plan.next(listOf("a"), generation = 1, forward = true)
		plan.clear()
		val step = plan.next(listOf("a"), generation = 3, forward = false)
		step.cancel shouldBe false
		step.load shouldContainExactly listOf("a")
	}

	test("only the latest covers are remembered") {
		val plan = CardImagePrefetchPlan(remember = 2)
		plan.next(listOf("a", "b", "c"), generation = 1, forward = true)
		plan.next(listOf("a", "c"), generation = 1, forward = true).load shouldContainExactly listOf("a")
	}
})
