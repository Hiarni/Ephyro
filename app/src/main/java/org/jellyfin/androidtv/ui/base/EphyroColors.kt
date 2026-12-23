package org.jellyfin.androidtv.ui.base

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import org.jellyfin.androidtv.preference.constant.AppTheme

/** The colours one [AppTheme] paints the app with. */
@Immutable
data class EphyroPalette(
	/** Progress, switches, badges and tinted buttons. */
	val accent: Color,
	/** A light tone of [accent], for what lies on pictures. */
	val accentLight: Color,
	/** Beside the accent: the letter bar of the libraries. */
	val second: Color,
	val background: Color,
	val surface: Color,
	val surfaceHigh: Color,
	/** Text, and the ground of focused buttons. */
	val text: Color,
	val textSecondary: Color,
	val textMuted: Color,
	/** Letters that only have to be there, not to be read. */
	val textFaint: Color,
	/** Text on a tint of [accent]. */
	val onTint: Color,
	val disabled: Color,
	/** Switches that are off and quiet badges. */
	val control: Color,
	/** The part of a bar that is not filled. */
	val track: Color,
	/** A little above [background]: cells without content. */
	val empty: Color,
) {
	companion object {
		/** Deep night blue with the violet of the jellyfish in the app icon. */
		val DeepSea = EphyroPalette(
			accent = Color(0xFFA78BFA),
			accentLight = Color(0xFFC9B8FF),
			second = Color(0xFFF472B6),
			background = Color(0xFF0A0E1C),
			surface = Color(0xFF141A30),
			surfaceHigh = Color(0xFF1E2547),
			text = Color(0xFFF4F1FF),
			textSecondary = Color(0xFFA9AECB),
			textMuted = Color(0xFF8A93B5),
			textFaint = Color(0xFF7A84AD),
			onTint = Color(0xFFE4DDFF),
			disabled = Color(0xFF5D6690),
			control = Color(0xFF4A5380),
			track = Color(0xFF2A3154),
			empty = Color(0xFF0F1426),
		)

		val Emerald = EphyroPalette(
			accent = Color(0xFF4ADE9A),
			accentLight = Color(0xFFA7F3D0),
			second = Color(0xFF2DD4BF),
			background = Color(0xFF06120E),
			surface = Color(0xFF0E211A),
			surfaceHigh = Color(0xFF17362B),
			text = Color(0xFFEFFBF5),
			textSecondary = Color(0xFFA3C4B6),
			textMuted = Color(0xFF82A596),
			textFaint = Color(0xFF729485),
			onTint = Color(0xFFD6F7E6),
			disabled = Color(0xFF547566),
			control = Color(0xFF3F6B5A),
			track = Color(0xFF1F4536),
			empty = Color(0xFF0A1914),
		)

		val MutedPurple = EphyroPalette(
			accent = Color(0xFF9C8FC4),
			accentLight = Color(0xFFC9C0E4),
			second = Color(0xFFC48FB0),
			background = Color(0xFF121118),
			surface = Color(0xFF1C1A26),
			surfaceHigh = Color(0xFF2B283A),
			text = Color(0xFFF0EEF6),
			textSecondary = Color(0xFFAEA9BF),
			textMuted = Color(0xFF918CA6),
			textFaint = Color(0xFF827D98),
			onTint = Color(0xFFE2DDF0),
			disabled = Color(0xFF666179),
			control = Color(0xFF57516F),
			track = Color(0xFF353147),
			empty = Color(0xFF171520),
		)

		/** Pure black, so the pixels of an OLED screen stay off, with the violet of [DeepSea]. */
		val Black = EphyroPalette(
			accent = DeepSea.accent,
			accentLight = DeepSea.accentLight,
			second = DeepSea.second,
			background = Color(0xFF000000),
			surface = Color(0xFF101014),
			surfaceHigh = Color(0xFF1E1E26),
			text = Color(0xFFF5F5F7),
			textSecondary = Color(0xFFA6A6B0),
			textMuted = Color(0xFF8E8E9A),
			textFaint = Color(0xFF7C7C88),
			onTint = DeepSea.onTint,
			disabled = Color(0xFF62626E),
			control = Color(0xFF4B4B58),
			track = Color(0xFF2A2A33),
			empty = Color(0xFF08080B),
		)
	}
}

val AppTheme.palette: EphyroPalette
	get() = when (this) {
		AppTheme.DARK -> EphyroPalette.DeepSea
		AppTheme.EMERALD -> EphyroPalette.Emerald
		AppTheme.MUTED_PURPLE -> EphyroPalette.MutedPurple
		AppTheme.BLACK -> EphyroPalette.Black
	}

/**
 * The colours of the chosen [AppTheme]. Backed by snapshot state: what reads them while composing or drawing follows a
 * change at once, so never keep one in a top-level val.
 */
object EphyroColors {
	var palette by mutableStateOf(EphyroPalette.DeepSea)

	val Accent get() = palette.accent
	val AccentLight get() = palette.accentLight
	val Second get() = palette.second
	val Background get() = palette.background
	val Surface get() = palette.surface
	val SurfaceHigh get() = palette.surfaceHigh
	val Text get() = palette.text
	val TextSecondary get() = palette.textSecondary
	val TextMuted get() = palette.textMuted
	val TextFaint get() = palette.textFaint
	val OnTint get() = palette.onTint
	val Disabled get() = palette.disabled
	val Control get() = palette.control
	val Track get() = palette.track
	val Empty get() = palette.empty

	/** Favourites and what else is switched on, the same in every theme. */
	val Pink = Color(0xFFF472B6)
}
