package org.jellyfin.playback.core.model

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe

class VideoSizeTests : FunSpec({
	test("square pixels keep the ratio of the sides") {
		VideoSize(1920, 1080).aspectRatio shouldBe (16f / 9f plusOrMinus 0.001f)
	}

	test("anamorphic video is shown with its pixel ratio") {
		// Widescreen PAL channel or DVD
		VideoSize(720, 576, 64f / 45f).aspectRatio shouldBe (16f / 9f plusOrMinus 0.001f)
	}

	test("no video has no ratio") {
		VideoSize.EMPTY.aspectRatio shouldBe 0f
	}
})
