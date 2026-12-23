package org.jellyfin.androidtv.ui.base.focus

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.graphics.Color
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.FocusFrameColor
import org.jellyfin.androidtv.preference.constant.FocusFrameStyle
import org.jellyfin.androidtv.ui.base.EphyroColors

/** Saturation and value of the custom colour: light and soft, as the presets, so every hue fits the deep-sea theme. */
const val FOCUS_FRAME_CUSTOM_SATURATION = 0.35f
const val FOCUS_FRAME_CUSTOM_VALUE = 1f
const val FOCUS_FRAME_HUE_MAX = 359

/** What the focused card's frame looks like: the style and the colour its bands are drawn in. */
@Immutable
data class FocusFrameLook(val style: FocusFrameStyle, val color: Color) {
	companion object {
		val Default = FocusFrameLook(FocusFrameStyle.HALO, focusFrameColor(FocusFrameColor.SCHEME, 0))
	}
}

/** The three settings of the frame as the settings page shows them. */
@Immutable
data class FocusFrameChoice(val style: FocusFrameStyle, val color: FocusFrameColor, val hue: Int) {
	val look: FocusFrameLook get() = FocusFrameLook(style, focusFrameColor(color, hue))
}

/** The colour of [preset], for [FocusFrameColor.SCHEME] that of the app theme, or for [FocusFrameColor.CUSTOM] the custom colour of [hue]. */
fun focusFrameColor(preset: FocusFrameColor, hue: Int): Color = when (preset) {
	FocusFrameColor.SCHEME -> EphyroColors.AccentLight
	else -> preset.argb?.let { Color(it) } ?: customFocusFrameColor(hue)
}

/** The custom colour of [hue] (wrapped into 0–359) with the fixed saturation and value. */
fun customFocusFrameColor(hue: Int): Color = Color.hsv(
	hue = Math.floorMod(hue, FOCUS_FRAME_HUE_MAX + 1).toFloat(),
	saturation = FOCUS_FRAME_CUSTOM_SATURATION,
	value = FOCUS_FRAME_CUSTOM_VALUE,
)

/**
 * The focus frame settings, read from the preferences once and shared as [State] by every card of every screen: a card
 * reads [look] only while it draws its frame, so a change on the settings page redraws just the focused card. Changes go
 * through the setters, which save them and update the state. Main thread only.
 */
@Stable
class FocusFrameSettings(private val userPreferences: UserPreferences) {
	private val choiceState = mutableStateOf(
		FocusFrameChoice(
			style = userPreferences[UserPreferences.focusFrameStyle],
			color = userPreferences[UserPreferences.focusFrameColor],
			hue = userPreferences[UserPreferences.focusFrameHue].coerceIn(0, FOCUS_FRAME_HUE_MAX),
		)
	)
	// Derived, so it follows the app theme too
	private val lookState = derivedStateOf(structuralEqualityPolicy()) { choiceState.value.look }

	val choice: State<FocusFrameChoice> get() = choiceState
	val look: State<FocusFrameLook> get() = lookState

	fun setStyle(style: FocusFrameStyle) {
		if (style == choiceState.value.style) return
		userPreferences[UserPreferences.focusFrameStyle] = style
		choiceState.value = choiceState.value.copy(style = style)
	}

	fun setColor(color: FocusFrameColor) {
		if (color == choiceState.value.color) return
		userPreferences[UserPreferences.focusFrameColor] = color
		choiceState.value = choiceState.value.copy(color = color)
	}

	/** Sets the hue of the custom colour and picks the custom colour. */
	fun setHue(hue: Int) {
		val value = hue.coerceIn(0, FOCUS_FRAME_HUE_MAX)
		val current = choiceState.value
		if (value == current.hue && current.color == FocusFrameColor.CUSTOM) return
		userPreferences[UserPreferences.focusFrameHue] = value
		if (current.color != FocusFrameColor.CUSTOM) userPreferences[UserPreferences.focusFrameColor] = FocusFrameColor.CUSTOM
		choiceState.value = current.copy(color = FocusFrameColor.CUSTOM, hue = value)
	}
}
