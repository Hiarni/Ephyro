package org.jellyfin.androidtv.preference.constant

import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

enum class AppTheme(
	override val nameRes: Int,
	val descriptionRes: Int,
) : PreferenceEnum {
	/**
	 * The default dark theme, a deep night blue
	 */
	DARK(R.string.pref_theme_dark, R.string.pref_theme_dark_description),

	/**
	 * The "classic" emerald theme
	 */
	EMERALD(R.string.pref_theme_emerald, R.string.pref_theme_emerald_description),

	/**
	 * A theme with a more muted accent color, inspired by CTalvio's Monochromic CSS theme for Jellyfin Web
	 */
	MUTED_PURPLE(R.string.pref_theme_muted_purple, R.string.pref_theme_muted_purple_description),

	/**
	 * Pure black for OLED screens
	 */
	BLACK(R.string.pref_theme_black, R.string.pref_theme_black_description),
}
