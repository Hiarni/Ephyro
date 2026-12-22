package org.jellyfin.androidtv.ui.composable

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class RemoteImageTests : FunSpec({
	context("sizes itself like the image view with adjustViewBounds") {
		test("a fixed size stays, with or without an image (now playing chip, Dream cover, photo player)") {
			val fixed = Constraints.fixed(70, 70)
			adjustViewBoundsSize(fixed, Size(1000f, 1000f)) shouldBe IntSize(70, 70)
			adjustViewBoundsSize(fixed, Size(32f, 32f)) shouldBe IntSize(70, 70)
			adjustViewBoundsSize(fixed, Size.Unspecified) shouldBe IntSize(70, 70)
			adjustViewBoundsSize(fixed, null) shouldBe IntSize(70, 70)
		}

		test("a fixed height takes the width from the aspect ratio, also for small images (logos in Next up and Still watching)") {
			val logo = Constraints(minWidth = 0, maxWidth = 1824, minHeight = 150, maxHeight = 150)
			adjustViewBoundsSize(logo, Size(800f, 310f)) shouldBe IntSize(387, 150)
			adjustViewBoundsSize(logo, Size(300f, 116f)) shouldBe IntSize(387, 150)
			// The square BlurHash while loading
			adjustViewBoundsSize(logo, Size(32f, 32f)) shouldBe IntSize(150, 150)
			// Wider than the space: the width stops at the maximum, the height stays
			adjustViewBoundsSize(logo, Size(4000f, 100f)) shouldBe IntSize(1824, 150)
			// Nothing loaded yet: no width
			adjustViewBoundsSize(logo, Size.Unspecified) shouldBe IntSize(0, 150)
		}

		test("open sides keep a fitting image's own size and shrink a larger one (audio now playing cover)") {
			val area = Constraints(maxWidth = 500, maxHeight = 500)
			adjustViewBoundsSize(area, Size(300f, 300f)) shouldBe IntSize(300, 300)
			adjustViewBoundsSize(area, Size(1000f, 1000f)) shouldBe IntSize(500, 500)
			adjustViewBoundsSize(area, Size(1000f, 500f)) shouldBe IntSize(500, 250)
			adjustViewBoundsSize(area, Size(400f, 800f)) shouldBe IntSize(250, 500)
			// The 32 px BlurHash shows at its own size, as it did in the image view
			adjustViewBoundsSize(area, Size(32f, 32f)) shouldBe IntSize(32, 32)
			adjustViewBoundsSize(area, null) shouldBe IntSize(0, 0)
		}

		test("unbounded sides take the image size") {
			adjustViewBoundsSize(Constraints(), Size(640f, 480f)) shouldBe IntSize(640, 480)
		}

		test("the result never breaks the minimum constraints") {
			val minimum = Constraints(minWidth = 100, maxWidth = 500, minHeight = 0, maxHeight = 500)
			adjustViewBoundsSize(minimum, Size(32f, 32f)) shouldBe IntSize(100, 32)
		}
	}

	test("the BlurHash shows only while something loads, not in light mode and not with little memory") {
		showsBlurHash(url = "https://server/image", lightMode = false, lowRamDevice = false) shouldBe true
		showsBlurHash(url = null, lightMode = false, lowRamDevice = false) shouldBe false
		showsBlurHash(url = "https://server/image", lightMode = true, lowRamDevice = false) shouldBe false
		showsBlurHash(url = "https://server/image", lightMode = false, lowRamDevice = true) shouldBe false
	}

	test("images fade in for 100 ms, in light mode not at all") {
		crossfadeMillis(lightMode = false) shouldBe 100
		crossfadeMillis(lightMode = true) shouldBe 0
	}
})
