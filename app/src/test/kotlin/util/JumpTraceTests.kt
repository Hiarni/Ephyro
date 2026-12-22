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
