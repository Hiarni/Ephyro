package org.jellyfin.androidtv.ui.startup

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.startup.composable.ListFocusRules

class ListFocusRulesTests : FunSpec({
	test("starts on the first entry, or on none in an empty list") {
		ListFocusRules.next(emptyList(), listOf("a", "b"), null) shouldBe "a"
		ListFocusRules.next(emptyList(), emptyList<String>(), null) shouldBe null
	}

	test("stays on its entry when others are added in front") {
		ListFocusRules.next(listOf("b"), listOf("a", "b", "c"), "b") shouldBe "b"
	}

	test("comes back to the entry it was on") {
		ListFocusRules.next(emptyList(), listOf("a", "b", "c"), "c") shouldBe "c"
	}

	test("goes to the next one after its entry was removed, at the end to the one before") {
		ListFocusRules.next(listOf("a", "b", "c"), listOf("a", "c"), "b") shouldBe "c"
		ListFocusRules.next(listOf("a", "b", "c"), listOf("a", "b"), "c") shouldBe "b"
		ListFocusRules.next(listOf("a"), emptyList(), "a") shouldBe null
	}
})
