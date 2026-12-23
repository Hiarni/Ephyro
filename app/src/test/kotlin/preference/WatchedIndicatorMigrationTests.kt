package org.jellyfin.androidtv.preference

import android.content.SharedPreferences
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

private const val EPISODES_ONLY =
	"movies.watched,series.watched,collections.watched,music.watched,photos.watched,recordings.watched"

class WatchedIndicatorMigrationTests : FunSpec({
	fun migrate(stored: String?): Map<String, Any> {
		val written = mutableMapOf<String, Any>()
		val preferences = mockk<SharedPreferences>()
		every { preferences.getString("pref_watched_indicator_behavior", null) } returns stored
		val editor = mockk<SharedPreferences.Editor>()
		every { editor.putBoolean(any(), any()) } answers {
			written[firstArg()] = secondArg<Boolean>()
			editor
		}
		every { editor.putString(any(), any()) } answers {
			written[firstArg()] = secondArg<String>()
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
		migrate("EPISODES_ONLY") shouldBe mapOf("card_badge_count" to false, "card_badge_hidden" to EPISODES_ONLY)
		migrate("NEVER") shouldBe mapOf("card_badge_count" to false, "card_badge_watched" to false)
	}
})
