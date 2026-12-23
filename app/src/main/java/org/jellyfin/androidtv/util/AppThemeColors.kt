package org.jellyfin.androidtv.util

import android.content.Context
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.AppTheme
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.palette

/** Paints the app in the stored [AppTheme] from the first frame on. Without Koin, not every process of the app has it. */
fun applyStoredAppTheme(context: Context) {
	val stored = context.defaultSharedPreferences.getString(UserPreferences.appTheme.key, null)
	val theme = AppTheme.entries.firstOrNull { it.name == stored } ?: UserPreferences.appTheme.defaultValue
	EphyroColors.palette = theme.palette
}
