package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class PlaybackStateTests : FunSpec({
	test("the states keep their names and order") {
		PlaybackState.entries.map { it.name } shouldBe listOf("PLAYING", "PAUSED", "BUFFERING", "IDLE", "SEEKING", "UNDEFINED", "ERROR")
	}
})
