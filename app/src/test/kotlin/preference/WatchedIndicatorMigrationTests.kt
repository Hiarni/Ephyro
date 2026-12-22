package org.jellyfin.androidtv.preference

import android.content.SharedPreferences
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

class WatchedIndicatorMigrationTests : FunSpec({
	fun migrate(stored: String?): Map<String, Boolean> {
		val written = mutableMapOf<String, Boolean>()
		val preferences = mockk<SharedPreferences>()
		every { preferences.getString("pref_watched_indicator_behavior", null) } returns stored
		val editor = mockk<SharedPreferences.Editor>()
		every { editor.putBoolean(any(), any()) } answers {
			written[firstArg()] = secondArg()
			editor
		}
		every { editor.remove(any()) } returns editor

		editor.migrateWatchedIndicator(preferences)

		verify(exactly = 1) { editor.remove("pref_watched_indicator_behavior") }
		return written
	}

	test("always or never set keeps the badge settings") {
		migrate(null) shouldBe emptyMap()
		migrate("ALWAYS") shouldBe emptyMap()
	}

	test("each choice hides what it hid before") {
		migrate("HIDE_UNWATCHED") shouldBe mapOf("card_badge_count" to false)
		migrate("EPISODES_ONLY") shouldBe mapOf("card_badge_count" to false, "card_badge_watched_episodes_only" to true)
		migrate("NEVER") shouldBe mapOf("card_badge_count" to false, "card_badge_watched" to false)
	}
})
