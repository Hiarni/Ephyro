package org.jellyfin.playback.media3.session

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.playback.core.model.PlayState

class ServiceNeedTests : FunSpec({
	test("the service runs while something plays, and goes with the queue") {
		serviceNeed(hasEntry = false, PlayState.STOPPED) shouldBe ServiceNeed.STOP
		serviceNeed(hasEntry = true, PlayState.STOPPED) shouldBe ServiceNeed.KEEP
		serviceNeed(hasEntry = true, PlayState.PLAYING) shouldBe ServiceNeed.START
		serviceNeed(hasEntry = true, PlayState.PAUSED) shouldBe ServiceNeed.KEEP
		serviceNeed(hasEntry = false, PlayState.PLAYING) shouldBe ServiceNeed.STOP
	}
})
