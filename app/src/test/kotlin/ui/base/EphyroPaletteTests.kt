package org.jellyfin.androidtv.ui.base

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.comparables.shouldBeGreaterThanOrEqualTo
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.AppTheme
import org.jellyfin.androidtv.preference.constant.CardBadgeColor
import org.jellyfin.androidtv.preference.constant.FocusFrameColor
import org.jellyfin.androidtv.preference.constant.FocusFrameStyle
import org.jellyfin.androidtv.ui.base.badge.cardBadgeColor
import org.jellyfin.androidtv.ui.base.focus.FocusFrameSettings
import org.jellyfin.androidtv.ui.base.focus.focusFrameColor

private fun contrast(a: Color, b: Color): Float {
	val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
	return (light + 0.05f) / (dark + 0.05f)
}

class EphyroPaletteTests : FunSpec({
	afterTest { EphyroColors.palette = AppTheme.DARK.palette }

	test("every theme has its own colours, the default is the deep sea") {
		AppTheme.entries.map { it.palette }.toSet().size shouldBe AppTheme.entries.size
		UserPreferences.appTheme.defaultValue.palette shouldBe EphyroPalette.DeepSea
		EphyroPalette.Black.background shouldBe Color.Black
	}

	test("text is readable in every theme") {
		for (theme in AppTheme.entries) with(theme.palette) {
			for (ground in listOf(background, surface, surfaceHigh)) withClue("$theme on $ground") {
				contrast(text, ground) shouldBeGreaterThanOrEqualTo 7f
				contrast(textSecondary, ground) shouldBeGreaterThanOrEqualTo 4.5f
			}
			withClue("$theme") {
				contrast(textMuted, background) shouldBeGreaterThanOrEqualTo 4.5f
				contrast(textMuted, surface) shouldBeGreaterThanOrEqualTo 4.5f
				contrast(textFaint, background) shouldBeGreaterThanOrEqualTo 4.5f
				// The selected cell of the guide and active chips
				contrast(background, accent) shouldBeGreaterThanOrEqualTo 4.5f
				contrast(onTint, accent.copy(alpha = 0.35f).compositeOver(background)) shouldBeGreaterThanOrEqualTo 4.5f
			}
		}
	}

	test("the controls follow the chosen theme") {
		for (theme in AppTheme.entries) {
			EphyroColors.palette = theme.palette
			val scheme = colorScheme()
			scheme.background shouldBe theme.palette.background
			scheme.rangeControlFill shouldBe theme.palette.accent
			scheme.selectionControlActive shouldBe theme.palette.accent
			scheme.buttonFocused shouldBe theme.palette.text
			// What is typed stands on the background of the page
			contrast(scheme.onInputFocused, scheme.background) shouldBeGreaterThanOrEqualTo 4.5f
		}
	}

	test("frame and badges in the colour of the theme follow it, presets stay") {
		EphyroColors.palette = AppTheme.EMERALD.palette
		focusFrameColor(FocusFrameColor.SCHEME, 0) shouldBe EphyroPalette.Emerald.accentLight
		cardBadgeColor(CardBadgeColor.VIOLET, 0) shouldBe EphyroPalette.Emerald.accent
		focusFrameColor(FocusFrameColor.LAVENDER, 0) shouldBe Color(0xFFC9B8FF)
	}

	test("a frame that is already shown changes with the theme") {
		val settings = FocusFrameSettings(mockk<UserPreferences> {
			every { this@mockk[UserPreferences.focusFrameStyle] } returns FocusFrameStyle.HALO
			every { this@mockk[UserPreferences.focusFrameColor] } returns FocusFrameColor.SCHEME
			every { this@mockk[UserPreferences.focusFrameHue] } returns 0
		})
		settings.look.value.color shouldBe EphyroPalette.DeepSea.accentLight
		EphyroColors.palette = AppTheme.MUTED_PURPLE.palette
		settings.look.value.color shouldBe EphyroPalette.MutedPurple.accentLight
	}
})
