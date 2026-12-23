package org.jellyfin.androidtv.preference

import android.content.SharedPreferences
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.preference.constant.ClockStyle
import org.jellyfin.androidtv.preference.constant.FocusFrameColor
import org.jellyfin.androidtv.util.UiScale

private val FORMER = mapOf(
	"clock_style" to "PLAIN",
	"clock_date" to false,
	"clock_color" to "MOON_WHITE",
	"screensaver_agerating_max" to 13,
	"media_segment_actions" to "Intro=ASK_TO_SKIP,Outro=ASK_TO_SKIP",
	"ui_scale_percent" to 100,
	"cover_rounded_corners" to true,
	"details_cast_enabled" to true,
	"details_cast_size_dp" to 130,
	"details_chapters_enabled" to true,
)

class ShippedDefaultsTests : FunSpec({
	fun update(vararg changed: String): Map<String, Any> {
		val written = mutableMapOf<String, Any>()
		val preferences = mockk<SharedPreferences>()
		every { preferences.contains(any()) } answers { firstArg<String>() in changed }
		val editor = mockk<SharedPreferences.Editor>()
		every { editor.putBoolean(any(), any()) } answers {
			written[firstArg()] = secondArg<Boolean>()
			editor
		}
		every { editor.putInt(any(), any()) } answers {
			written[firstArg()] = secondArg<Int>()
			editor
		}
		every { editor.putString(any(), any()) } answers {
			written[firstArg()] = secondArg<String>()
			editor
		}

		editor.keepFormerDefaults(preferences)
		return written
	}

	test("a fresh install starts with the look Ephyro ships") {
		UserPreferences.uiScalePercent.defaultValue shouldBe 80
		(UserPreferences.uiScalePercent.defaultValue in UiScale.options) shouldBe true
		UserPreferences.coverRoundedCorners.defaultValue shouldBe false
		UserPreferences.clockLook.style.defaultValue shouldBe ClockStyle.BOLD
		UserPreferences.clockLook.color.defaultValue shouldBe FocusFrameColor.GOLD
		UserPreferences.clockLook.date.defaultValue shouldBe true
		UserPreferences.castEnabled.defaultValue shouldBe false
		UserPreferences.chaptersEnabled.defaultValue shouldBe false
	}

	test("the home screen starts with new media, then what to go on with") {
		with(UserSettingPreferences) {
			listOf(
				homesection0, homesection1, homesection2, homesection3, homesection4,
				homesection5, homesection6, homesection7, homesection8, homesection9,
			)
		}.map { it.defaultValue }.filterNot { it == HomeSectionType.NONE } shouldContainExactly listOf(
			HomeSectionType.LIBRARY_TILES_SMALL,
			HomeSectionType.LATEST_MEDIA,
			HomeSectionType.RESUME,
			HomeSectionType.NEXT_UP,
		)
	}

	test("an update keeps the former defaults of what was never changed") {
		update() shouldBe FORMER
	}

	test("an update leaves what was changed alone") {
		update("ui_scale_percent", "clock_style") shouldBe FORMER - "ui_scale_percent" - "clock_style"
		update(*FORMER.keys.toTypedArray()) shouldBe emptyMap()
	}
})
