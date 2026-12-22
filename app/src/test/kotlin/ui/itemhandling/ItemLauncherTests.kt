package org.jellyfin.androidtv.ui.itemhandling

import androidx.lifecycle.Lifecycle
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk

class ItemLauncherTests : FunSpec({
	fun lifecycle(state: Lifecycle.State) = mockk<Lifecycle> { every { currentState } returns state }

	test("what was loaded for a visible screen is handed over") {
		loadWhileStarted(lifecycle(Lifecycle.State.RESUMED)) { "channel" } shouldBe "channel"
		loadWhileStarted(lifecycle(Lifecycle.State.STARTED)) { "channel" } shouldBe "channel"
	}

	test("a screen left while loading gets nothing, so no playback starts afterwards") {
		val screen = mockk<Lifecycle>()
		every { screen.currentState } returns Lifecycle.State.RESUMED

		val result = loadWhileStarted(screen) {
			// Back pressed while the server answers
			every { screen.currentState } returns Lifecycle.State.DESTROYED
			"recording"
		}

		result.shouldBeNull()
	}

	test("an app sent to the background while loading starts nothing either") {
		loadWhileStarted(lifecycle(Lifecycle.State.CREATED)) { "chapter" }.shouldBeNull()
	}

	test("a failed load hands over nothing") {
		loadWhileStarted<String>(lifecycle(Lifecycle.State.RESUMED)) { null }.shouldBeNull()
	}
})
