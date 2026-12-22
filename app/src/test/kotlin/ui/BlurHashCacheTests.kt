package org.jellyfin.androidtv.ui

import androidx.compose.ui.unit.IntSize
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class BlurHashCacheTests : FunSpec({
	test("a broken hash from the server gives no placeholder and no crash") {
		// Rejected before the cache and the bitmap, which only exist on a device
		decodeBlurHash("", 32, 32) shouldBe null
		decodeBlurHash("broken", 32, 32) shouldBe null
		decodeBlurHash("LEHV6nWB2yk8pyo0adR*.7kCMdn", 32, 48) shouldBe null
		decodeBlurHash("00TI:ä", 32, 32) shouldBe null
	}

	test("an empty size gives no placeholder") {
		decodeBlurHash("00TI:j", 0, 32) shouldBe null
		decodeBlurHash("00TI:j", 32, -1) shouldBe null
	}

	test("placeholder size is 32 px on the short side, as AsyncImageView and the cards decode it") {
		blurHashPixelSize(1f) shouldBe IntSize(32, 32)
		blurHashPixelSize(2f / 3f) shouldBe IntSize(32, 48)
		blurHashPixelSize(16f / 9f) shouldBe IntSize(57, 32)
		blurHashPixelSize(0.5f) shouldBe IntSize(32, 64)
		blurHashPixelSize(2f) shouldBe IntSize(64, 32)
		blurHashPixelSize(1f, resolution = 16) shouldBe IntSize(16, 16)
	}

	test("an aspect ratio that is no positive number gives no placeholder") {
		blurHashPixelSize(0f) shouldBe null
		blurHashPixelSize(-1f) shouldBe null
		blurHashPixelSize(Float.NaN) shouldBe null
		blurHashPixelSize(Float.POSITIVE_INFINITY) shouldBe null
	}

	test("an absurd aspect ratio is clamped, so the decoded bitmap stays small") {
		blurHashPixelSize(1000f) shouldBe IntSize(512, 32)
		blurHashPixelSize(0.001f) shouldBe IntSize(32, 512)
	}
})
