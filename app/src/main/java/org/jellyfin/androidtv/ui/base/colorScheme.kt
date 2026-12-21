package org.jellyfin.androidtv.ui.base

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import org.jellyfin.design.Tokens

/** Ephyro's accent: the violet and pink of the jellyfish in the app icon. */
object EphyroColors {
	val Violet = Color(0xFFA78BFA)
	val Pink = Color(0xFFF472B6)

	// Tiefsee: deep night blue as the ground, light lavender for text and focused buttons
	val Background = Color(0xFF0A0E1C)
	val Surface = Color(0xFF141A30)
	val SurfaceHigh = Color(0xFF1E2547)
	val Text = Color(0xFFF4F1FF)
	val TextSecondary = Color(0xFFA9AECB)
	val TextMuted = Color(0xFF8A93B5)
}

fun colorScheme(): ColorScheme = ColorScheme(
	background = EphyroColors.Background,
	onBackground = EphyroColors.Text,
	button = EphyroColors.Violet.copy(alpha = 0.2f),
	onButton = Color(0xFFE4DDFF),
	buttonFocused = EphyroColors.Text,
	onButtonFocused = EphyroColors.Background,
	buttonDisabled = EphyroColors.Violet.copy(alpha = 0.1f),
	onButtonDisabled = Color(0xFF5D6690),
	buttonActive = EphyroColors.Violet.copy(alpha = 0.35f),
	onButtonActive = Color(0xFFFFFFFF),
	input = EphyroColors.SurfaceHigh,
	onInput = Color(0xFFE4DDFF),
	inputFocused = EphyroColors.Text,
	onInputFocused = EphyroColors.Background,
	selectionControl = Color(0xFF4A5380),
	onSelectionControl = EphyroColors.Text,
	selectionControlActive = EphyroColors.Violet,
	rangeControlBackground = Color(0xFF2A3154),
	rangeControlFill = EphyroColors.Violet,
	rangeControlKnob = Tokens.Color.colorBluegrey100,
	seekbarBuffer = Tokens.Color.colorBluegrey300,
	recording = Tokens.Color.colorRed300,
	onRecording = Tokens.Color.colorRed25,
	badge = EphyroColors.Violet,
	onBadge = Tokens.Color.colorBluegrey100,
	listHeader = EphyroColors.Text,
	listOverline = EphyroColors.TextMuted,
	listHeadline = EphyroColors.Text,
	listCaption = EphyroColors.TextSecondary,
	listButton = Color.Transparent,
	listButtonFocused = EphyroColors.SurfaceHigh,
	surface = EphyroColors.Surface,
	scrim = Tokens.Color.colorBlack.copy(alpha = 0.67f),
)

@Immutable
data class ColorScheme(
	val background: Color,
	val onBackground: Color,

	val button: Color,
	val onButton: Color,
	val buttonFocused: Color,
	val onButtonFocused: Color,
	val buttonDisabled: Color,
	val onButtonDisabled: Color,
	val buttonActive: Color,
	val onButtonActive: Color,

	val input: Color,
	val onInput: Color,
	val inputFocused: Color,
	val onInputFocused: Color,

	val selectionControl: Color,
	val onSelectionControl: Color,
	val selectionControlActive: Color,

	val rangeControlBackground: Color,
	val rangeControlFill: Color,
	val rangeControlKnob: Color,
	val seekbarBuffer: Color,

	val recording: Color,
	val onRecording: Color,

	val badge: Color,
	val onBadge: Color,

	val listHeader: Color,
	val listOverline: Color,
	val listHeadline: Color,
	val listCaption: Color,
	val listButton: Color,
	val listButtonFocused: Color,

	val surface: Color,
	val scrim: Color,
)

val LocalColorScheme = staticCompositionLocalOf { colorScheme() }
