package org.jellyfin.androidtv.ui.base

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import org.jellyfin.design.Tokens

/** The colours of the controls in the chosen theme. Provided once at the root, see [EphyroColors]. */
fun colorScheme(): ColorScheme = ColorScheme(
	background = EphyroColors.Background,
	onBackground = EphyroColors.Text,
	button = EphyroColors.Accent.copy(alpha = 0.2f),
	onButton = EphyroColors.OnTint,
	buttonFocused = EphyroColors.Text,
	onButtonFocused = EphyroColors.Background,
	buttonDisabled = EphyroColors.Accent.copy(alpha = 0.1f),
	onButtonDisabled = EphyroColors.Disabled,
	buttonActive = EphyroColors.Accent.copy(alpha = 0.35f),
	onButtonActive = Color(0xFFFFFFFF),
	input = EphyroColors.SurfaceHigh,
	onInput = EphyroColors.OnTint,
	inputFocused = EphyroColors.Text,
	// Only the frame of a field changes, not what is behind its text
	onInputFocused = EphyroColors.Text,
	selectionControl = EphyroColors.Control,
	onSelectionControl = EphyroColors.Text,
	selectionControlActive = EphyroColors.Accent,
	rangeControlBackground = EphyroColors.Track,
	rangeControlFill = EphyroColors.Accent,
	rangeControlKnob = Tokens.Color.colorBluegrey100,
	seekbarBuffer = Tokens.Color.colorBluegrey300,
	recording = Tokens.Color.colorRed300,
	onRecording = Tokens.Color.colorRed25,
	badge = EphyroColors.Accent,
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
