package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.tv.list.KeyRepeatBrake

class KeyRepeatBrakeTests : FunSpec({
	// Viewport 0..800 px, lines of 200 px
	fun drop(repeat: Int, start: Int?, end: Int?) = KeyRepeatBrake.shouldDrop(
		repeatCount = repeat,
		focusedStart = start,
		focusedEnd = end,
		viewportStart = 0,
		viewportEnd = 800,
		lineSize = 200,
	)

	test("a single press always moves") {
		drop(repeat = 0, start = null, end = null) shouldBe false
		drop(repeat = 0, start = 5000, end = 5180) shouldBe false
	}

	test("a held key moves on while the focused card is in view or one line beyond") {
		drop(repeat = 3, start = 300, end = 480) shouldBe false
		drop(repeat = 3, start = 820, end = 1000) shouldBe false
		drop(repeat = 3, start = -180, end = 0) shouldBe false
	}

	test("a held key waits while the scroll is more than a line behind") {
		drop(repeat = 3, start = 1100, end = 1280) shouldBe true
		drop(repeat = 3, start = -500, end = -320) shouldBe true
	}

	test("a held key waits while the focused card is not laid out") {
		drop(repeat = 1, start = null, end = null) shouldBe true
	}
})
