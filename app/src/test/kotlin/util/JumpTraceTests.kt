package org.jellyfin.androidtv.util

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import org.jellyfin.androidtv.util.perf.JumpTrace
import java.io.PrintWriter
import java.io.StringWriter

private fun printed(): String {
	val text = StringWriter()
	PrintWriter(text).use { JumpTrace.print(it) }
	return text.toString()
}

/** The steps of the latest jump, without the times of the library loading and the header details after them. */
private fun jumpLines(): List<String> = printed().lines()
	.takeWhile { !it.startsWith(JumpTrace.LOAD_TITLE) }
	.map { it.trim() }
	.filter { it.isNotEmpty() }
	.drop(2)
	.map { it.substringAfter("  ") }

class JumpTraceTests : FunSpec({
	test("the latest jump prints its steps in order, a new one starts anew") {
		JumpTrace.begin("M", 1)
		JumpTrace.mark(JumpTrace.Event.TARGET, 300, JumpTrace.Source.COUNT.ordinal)

		JumpTrace.begin("S", 2)
		JumpTrace.mark(JumpTrace.Event.TARGET, 558, JumpTrace.Source.LETTER_INDEX.ordinal)
		JumpTrace.mark(JumpTrace.Event.REQUEST_START, 534, 60)
		JumpTrace.mark(JumpTrace.Event.REQUEST_END, 534, 60)
		JumpTrace.mark(JumpTrace.Event.REQUEST_END, 100, -1)
		JumpTrace.mark(JumpTrace.Event.TARGET_SET, 558)
		JumpTrace.mark(JumpTrace.Event.FOCUS_SET, 558, 1)

		val text = printed()
		text shouldContain "jump to \"S\""
		text shouldNotContain "target 300"
		jumpLines() shouldBe listOf(
			"letter picked (jump 2)",
			"target 558 (letter_index)",
			"request 534+60 started",
			"request 534 answered: 60 items",
			"request 100 failed",
			"target 558 set, pages in the grid",
			"focus set on 558",
		)
	}

	test("the late end of a replaced jump stays out of the newer one, the wait for its load shows") {
		JumpTrace.begin("R", 4)
		val old = JumpTrace.current()
		JumpTrace.markFor(old, JumpTrace.Event.REQUEST_START, 400, 125)

		JumpTrace.begin("S", 5)
		val latest = JumpTrace.current()
		latest shouldBe 5
		JumpTrace.markFor(latest, JumpTrace.Event.WAIT_RUNNING, 100)
		JumpTrace.markFor(old, JumpTrace.Event.REQUEST_END, 400, 125)
		JumpTrace.markFor(old, JumpTrace.Event.DROPPED, old)
		JumpTrace.markFor(latest, JumpTrace.Event.WAIT_DONE, 600)
		JumpTrace.markFor(latest, JumpTrace.Event.TARGET_SET, 558)

		jumpLines() shouldBe listOf(
			"letter picked (jump 5)",
			"waiting for a load that runs already (100 items loaded)",
			"that load is over (600 items loaded)",
			"target 558 set, pages in the grid",
		)
	}

	test("the ring keeps the latest events of a long jump") {
		JumpTrace.begin("A", 3)
		repeat(100) { JumpTrace.mark(JumpTrace.Event.REQUEST_START, it, 1) }

		val text = printed()
		text shouldContain "(64 events"
		text shouldContain "request 99+1 started"
		text shouldNotContain "request 35+1 started"
	}

	test("the letter index shows its size, or none") {
		JumpTrace.index(709, System.nanoTime())
		printed() shouldContain "letter index: 709 titles"
		JumpTrace.noIndex()
		printed() shouldContain "letter index: none"
	}

	test("after the jump come the loading of the open query and the header details, a new query starts them anew") {
		val old = JumpTrace.query()
		JumpTrace.load(old, JumpTrace.LoadEvent.FIRST_PAGE_START, 100)
		val id = JumpTrace.query()
		JumpTrace.load(old, JumpTrace.LoadEvent.FIRST_PAGE_END, 100)
		JumpTrace.load(id, JumpTrace.LoadEvent.FIRST_PAGE_START, 100)
		JumpTrace.load(id, JumpTrace.LoadEvent.FIRST_PAGE_END, 100)
		JumpTrace.load(id, JumpTrace.LoadEvent.BACKGROUND_START, 100, 305)
		JumpTrace.load(id, JumpTrace.LoadEvent.BACKGROUND_START, 405, 304)
		JumpTrace.load(id, JumpTrace.LoadEvent.BACKGROUND_END, 405, 304)
		JumpTrace.load(id, JumpTrace.LoadEvent.BACKGROUND_END, 100, -1)
		JumpTrace.load(id, JumpTrace.LoadEvent.BACKGROUND_FAILED, 100)
		JumpTrace.details(id, JumpTrace.LoadEvent.DETAILS_START, 557)
		JumpTrace.details(id, JumpTrace.LoadEvent.DETAILS_END, 557, JumpTrace.DetailsResult.FOUND.ordinal)

		val lines = printed().lines().dropWhile { !it.startsWith(JumpTrace.LOAD_TITLE) }
			.map { it.trim() }
			.filter { it.isNotEmpty() }
			.map { it.substringAfter("  ").substringBefore(" (") }
		lines shouldBe listOf(
			JumpTrace.LOAD_TITLE,
			"first page 0+100 started",
			"first page answered: 100 items",
			"background request 100+305 started",
			"background request 405+304 started",
			"background request 405 answered: 304 items",
			"background request 100 failed",
			"background loading gave up after a failed request",
			JumpTrace.DETAILS_TITLE,
			"details of card 557 started",
			"details of card 557 answered with media details",
		)
		printed() shouldContain "background request 405 answered: 304 items ("
	}

})
