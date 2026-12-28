package org.jellyfin.androidtv.ui.composable

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe

class ResolutionNameTests : FunSpec({
	test("PAL is 576 and NTSC 480, also when the bars are cut off") {
		resolutionName(720, 576, interlaced = true) shouldBe "576i"
		resolutionName(1024, 576, interlaced = false) shouldBe "576p"
		resolutionName(1024, 428, interlaced = false) shouldBe "576p"
		resolutionName(720, 480, interlaced = false) shouldBe "480p"
		resolutionName(720, 400, interlaced = false) shouldBe "480p"
		resolutionName(1280, 534, interlaced = false) shouldBe "720p"
		resolutionName(1920, 800, interlaced = false) shouldBe "1080p"
		resolutionName(320, 240, interlaced = false).shouldBeNull()
	}
})
