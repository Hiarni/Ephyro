package org.jellyfin.androidtv.ui.composable

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.playback.core.model.PositionInfo
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class PlaybackTests : FunSpec({
	fun progress(active: Duration, duration: Duration) = PositionInfo.EMPTY.copy(active = active, duration = duration).progress()

	test("the progress follows the position and stays inside the bar") {
		progress(30.seconds, 2.minutes) shouldBe 0.25f
		progress(3.minutes, 2.minutes) shouldBe 1f
	}

	test("without a known duration there is no progress") {
		progress(30.seconds, Duration.ZERO) shouldBe 0f
		PositionInfo.EMPTY.progress() shouldBe 0f
	}
})
