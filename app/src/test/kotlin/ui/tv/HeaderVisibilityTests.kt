package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.preference.constant.ClockBehavior
import org.jellyfin.androidtv.ui.tv.header.HeaderVisibility
import org.jellyfin.androidtv.ui.tv.header.headerVisibility

class HeaderVisibilityTests : FunSpec({
	test("on normal screens the clock shows for always and in menus") {
		headerVisibility(ClockBehavior.ALWAYS, videoPlayer = false).clock shouldBe true
		headerVisibility(ClockBehavior.IN_MENUS, videoPlayer = false).clock shouldBe true
		headerVisibility(ClockBehavior.IN_VIDEO, videoPlayer = false).clock shouldBe false
		headerVisibility(ClockBehavior.NEVER, videoPlayer = false).clock shouldBe false
	}

	test("in video the clock shows for always and in video") {
		headerVisibility(ClockBehavior.ALWAYS, videoPlayer = true).clock shouldBe true
		headerVisibility(ClockBehavior.IN_VIDEO, videoPlayer = true).clock shouldBe true
		headerVisibility(ClockBehavior.IN_MENUS, videoPlayer = true).clock shouldBe false
		headerVisibility(ClockBehavior.NEVER, videoPlayer = true).clock shouldBe false
	}

	test("normal screens always have the home button and the now playing field, whatever the clock does") {
		ClockBehavior.entries.forEach { behavior ->
			val visibility = headerVisibility(behavior, videoPlayer = false)
			visibility.home shouldBe true
			visibility.nowPlaying shouldBe true
		}
	}

	test("in video there is neither a home button nor a now playing field") {
		ClockBehavior.entries.forEach { behavior ->
			val visibility = headerVisibility(behavior, videoPlayer = true)
			visibility.home shouldBe false
			visibility.nowPlaying shouldBe false
		}
	}

	test("the default setting shows everything on a normal screen") {
		headerVisibility(ClockBehavior.ALWAYS, videoPlayer = false) shouldBe HeaderVisibility(nowPlaying = true, home = true, clock = true)
	}
})
