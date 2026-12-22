package org.jellyfin.androidtv.ui.player

import androidx.compose.ui.unit.IntSize
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.preference.constant.ZoomMode
import org.jellyfin.androidtv.ui.player.base.videoPictureSize

class PlayerZoomTests : FunSpec({
	val screen = IntSize(1920, 1080)

	test("fit shows all of the picture") {
		// A wide film gets bars above and below, a 4:3 series left and right. Rounded down like in AspectRatioFrameLayout
		videoPictureSize(screen, 2.4f, ZoomMode.FIT) shouldBe IntSize(1920, 799)
		videoPictureSize(screen, 4f / 3f, ZoomMode.FIT) shouldBe IntSize(1440, 1080)
	}

	test("auto crop fills the screen and keeps the ratio") {
		videoPictureSize(screen, 2.4f, ZoomMode.AUTO_CROP) shouldBe IntSize(2592, 1080)
		videoPictureSize(screen, 1.5f, ZoomMode.AUTO_CROP) shouldBe IntSize(1920, 1280)
	}

	test("stretch fills the screen with the whole picture") {
		videoPictureSize(screen, 2.4f, ZoomMode.STRETCH) shouldBe screen
		videoPictureSize(screen, 4f / 3f, ZoomMode.STRETCH) shouldBe screen
	}

	test("up to one percent off fills the screen in every mode") {
		// 1920x1088, padded to a multiple of 16
		for (mode in ZoomMode.entries) videoPictureSize(screen, 1920f / 1088f, mode) shouldBe screen
	}

	test("without a known ratio the picture takes the screen") {
		for (mode in ZoomMode.entries) videoPictureSize(screen, 0f, mode) shouldBe screen
	}
})
