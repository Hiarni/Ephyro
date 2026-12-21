package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.Instant
import java.util.UUID

class SleepTimerTests : FunSpec({
	val start = Instant.parse("2026-12-21T21:00:00Z")

	afterTest { SleepTimer.clear() }

	test("pauses once when the time is up") {
		SleepTimer.start(30, start)
		SleepTimer.consumeIfDue(start.plusSeconds(29 * 60)) shouldBe false
		SleepTimer.consumeIfDue(start.plusSeconds(30 * 60)) shouldBe true
		SleepTimer.consumeIfDue(start.plusSeconds(31 * 60)) shouldBe false
		SleepTimer.isActive shouldBe false
	}

	test("a deadline from long ago is dropped without pausing") {
		SleepTimer.start(15, start)
		SleepTimer.consumeIfDue(start.plusSeconds(12 * 3600)) shouldBe false
		SleepTimer.isActive shouldBe false
	}

	test("end of item only stops after that item") {
		val episode = UUID.randomUUID()
		SleepTimer.stopAtEndOf(episode)
		SleepTimer.consumeIfDue(start) shouldBe false
		SleepTimer.consumeAtEndOf(UUID.randomUUID()) shouldBe false
		SleepTimer.isActive shouldBe false

		SleepTimer.stopAtEndOf(episode)
		SleepTimer.consumeAtEndOf(episode) shouldBe true
	}

	test("choosing minutes replaces end of item and the other way round") {
		SleepTimer.stopAtEndOf(UUID.randomUUID())
		SleepTimer.start(60, start)
		SleepTimer.endOfItemId shouldBe null

		SleepTimer.stopAtEndOf(UUID.randomUUID())
		SleepTimer.deadline shouldBe null
	}
})
