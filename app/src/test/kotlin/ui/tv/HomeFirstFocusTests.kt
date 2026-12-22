package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.tv.home.HomeFirstFocus

class HomeFirstFocusTests : FunSpec({
	test("the first rows still have to take the focus") {
		HomeFirstFocus().pending shouldBe true
	}

	test("once the focus landed, later rows leave it where it is") {
		val firstFocus = HomeFirstFocus()
		firstFocus.done()
		firstFocus.pending shouldBe false
	}

	test("a focus handed to the toolbar with the last row stays there when the sections arrive") {
		val firstFocus = HomeFirstFocus()
		firstFocus.done()
		firstFocus.handOut { true } shouldBe true
		firstFocus.pending shouldBe false
	}

	test("a focus nobody took over with the last row goes back into the rows when they arrive") {
		val firstFocus = HomeFirstFocus()
		firstFocus.done()
		firstFocus.handOut { false } shouldBe false
		firstFocus.pending shouldBe true
	}

	test("a later attempt of the handover that lands counts") {
		val firstFocus = HomeFirstFocus()
		firstFocus.done()
		firstFocus.handOut { false }
		firstFocus.handOut { true }
		firstFocus.pending shouldBe false
	}
})
