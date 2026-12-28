package org.jellyfin.androidtv.util.coil

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class FaceCircleTests : FunSpec({
	test("a portrait is cut above its middle") {
		// 2:3, 100 are left over: 20 above, 80 below
		faceTop(height = 300, side = 200) shouldBe 20
	}

	test("a square and a wide picture are cut from their top") {
		faceTop(height = 200, side = 200) shouldBe 0
		faceTop(height = 200, side = 300) shouldBe 0
	}
})
