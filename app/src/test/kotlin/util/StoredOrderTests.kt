package org.jellyfin.androidtv.util

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly

class StoredOrderTests : FunSpec({
	fun order(items: List<String>, stored: List<String>) = StoredOrder.apply(items, stored) { it }

	test("without a stored order everything stays as it is") {
		order(listOf("a", "b", "c"), emptyList()) shouldContainExactly listOf("a", "b", "c")
	}

	test("the stored order wins, keys that are gone are skipped") {
		order(listOf("a", "b", "c"), listOf("c", "x", "a", "b")) shouldContainExactly listOf("c", "a", "b")
	}

	test("something new goes behind the one it follows by default") {
		order(listOf("new", "a", "b", "after b", "c"), listOf("c", "b", "a")) shouldContainExactly
			listOf("new", "c", "b", "after b", "a")
	}

	test("moving stops at the ends") {
		val shown = listOf("a", "b", "c")
		StoredOrder.move(shown, emptyList(), "b", -1) shouldContainExactly listOf("b", "a", "c")
		StoredOrder.move(shown, emptyList(), "b", 1) shouldContainExactly listOf("a", "c", "b")
		StoredOrder.move(shown, emptyList(), "a", -1) shouldContainExactly shown
		StoredOrder.move(shown, emptyList(), "c", 1) shouldContainExactly shown
	}

	test("keys of another user survive a move") {
		StoredOrder.move(listOf("a", "b"), listOf("a", "other", "b"), "b", -1) shouldContainExactly listOf("b", "a", "other")
	}

	test("an unknown key changes nothing") {
		StoredOrder.move(listOf("a", "b"), listOf("b", "a"), "x", 1) shouldContainExactly listOf("b", "a")
	}

	test("the stored text survives blanks and doubles") {
		StoredOrder.parse(" ,a,,b,a") shouldContainExactly listOf("a", "b")
		StoredOrder.parse(StoredOrder.serialize(listOf("a", "b"))) shouldContainExactly listOf("a", "b")
		StoredOrder.parse("") shouldContainExactly emptyList()
	}
})
