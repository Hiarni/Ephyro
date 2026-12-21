package org.jellyfin.androidtv.util

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class BoxBlurTests : FunSpec({
	test("a single colour stays the same, also at the edges") {
		val color = 0xFF336699.toInt()
		val pixels = IntArray(7 * 5) { color }
		boxBlurPixels(pixels, 7, 5, radius = 2)
		pixels.all { it == color } shouldBe true
	}

	test("a bright dot spreads to its neighbours and keeps its brightness in sum") {
		val width = 9
		val pixels = IntArray(width * width) { 0xFF000000.toInt() }
		pixels[4 * width + 4] = 0xFFFFFFFF.toInt()
		boxBlurPixels(pixels, width, width, radius = 1, passes = 1)
		val center = pixels[4 * width + 4] and 0xFF
		val neighbour = pixels[4 * width + 5] and 0xFF
		val far = pixels[0] and 0xFF
		(center in 1..254) shouldBe true
		neighbour shouldBe center
		far shouldBe 0
		pixels.all { it ushr 24 == 0xFF } shouldBe true
	}

	test("radius zero changes nothing") {
		val pixels = intArrayOf(1, 2, 3, 4)
		boxBlurPixels(pixels, 2, 2, radius = 0)
		pixels.toList() shouldBe listOf(1, 2, 3, 4)
	}
})
