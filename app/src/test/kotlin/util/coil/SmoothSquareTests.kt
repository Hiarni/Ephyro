package org.jellyfin.androidtv.util.coil

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

private const val BLACK = 0xFF000000.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()
private const val GREY = 0xFF808080.toInt()
private const val RED = 0xFFFF0000.toInt()

class SmoothSquareTests : FunSpec({
	test("fine stripes become an even grey instead of losing every second line") {
		val stripes = IntArray(8 * 8) { if (it % 8 % 2 == 0) BLACK else WHITE }
		averageSquare(stripes, 8, 4).toSet() shouldBe setOf(GREY)
	}

	test("a pixel on the border counts with the part inside") {
		// 3 to 2: the middle column belongs half to each side
		val columns = IntArray(3 * 3) { if (it % 3 == 0) BLACK else WHITE }
		averageSquare(columns, 3, 2).toList() shouldBe listOf(0xFF555555.toInt(), WHITE, 0xFF555555.toInt(), WHITE)
	}

	test("see-through pixels do not change the colour") {
		averageSquare(intArrayOf(RED, 0, RED, 0), 2, 1).single() shouldBe 0x80FF0000.toInt()
	}

	test("nothing visible stays see-through") {
		averageSquare(IntArray(16), 4, 2).toSet() shouldBe setOf(0)
	}

	test("an even picture stays as it is in uneven steps") {
		averageSquare(IntArray(552 * 552) { RED }, 552, 56).toSet() shouldBe setOf(RED)
	}
})
