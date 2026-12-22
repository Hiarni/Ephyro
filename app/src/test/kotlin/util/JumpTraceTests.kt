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
		val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.drop(2).map { it.substringAfter("  ") }
		lines shouldBe listOf(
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

		val lines = printed().lines().map { it.trim() }.filter { it.isNotEmpty() }.drop(2).map { it.substringAfter("  ") }
		lines shouldBe listOf(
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
})
