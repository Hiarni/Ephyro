package org.jellyfin.androidtv.ui.base.motion

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.jellyfin.androidtv.preference.UserPreferences

class MotionSettingsTests : FunSpec({
	fun preferences(zoom: Int) = mockk<UserPreferences> {
		every { this@mockk[UserPreferences.cardZoom] } returns zoom
		every { this@mockk[UserPreferences.transitionsEnabled] } returns true
		every { this@mockk[UserPreferences.cardZoom] = any() } just runs
		every { this@mockk[UserPreferences.transitionsEnabled] = any() } just runs
	}

	test("the zoom stays within its range") {
		MotionSettings(preferences(300)).motion.value.cardZoom shouldBe 125
		val preferences = preferences(115)
		val settings = MotionSettings(preferences)
		settings.setCardZoom(10)
		settings.motion.value.cardScale shouldBe 1f
		verify(exactly = 1) { preferences[UserPreferences.cardZoom] = 100 }
	}

	test("an unchanged value is not saved") {
		val preferences = preferences(115)
		val settings = MotionSettings(preferences)
		settings.setCardZoom(115)
		settings.setTransitions(true)
		verify(exactly = 0) { preferences[UserPreferences.cardZoom] = any() }
		verify(exactly = 0) { preferences[UserPreferences.transitionsEnabled] = any() }
		settings.setTransitions(false)
		settings.motion.value.transitions shouldBe false
	}
})
