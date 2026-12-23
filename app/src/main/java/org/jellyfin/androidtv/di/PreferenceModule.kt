package org.jellyfin.androidtv.di

import android.content.Context
import org.jellyfin.androidtv.preference.LiveTvPreferences
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.androidtv.preference.SettingsBackup
import org.jellyfin.androidtv.preference.SystemPreferences
import org.jellyfin.androidtv.preference.TelemetryPreferences
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.preference.store.ApiDisplayPreferencesRemote
import org.jellyfin.androidtv.ui.base.badge.CardBadgeSettings
import org.jellyfin.androidtv.ui.base.clock.ClockSettings
import org.jellyfin.androidtv.ui.base.focus.FocusFrameSettings
import org.jellyfin.androidtv.ui.base.motion.MotionSettings
import org.jellyfin.androidtv.ui.shared.toolbar.ToolbarSettings
import org.jellyfin.androidtv.util.defaultSharedPreferences
import org.koin.dsl.module

val preferenceModule = module {
	single { PreferencesRepository(get(), get(), get()) }

	single { LiveTvPreferences(get()) }
	single { UserSettingPreferences(get()) }
	single { UserPreferences(get()) }
	// Read once, shared by the cards of every screen
	single { FocusFrameSettings(get()) }
	single { CardBadgeSettings(get()) }
	single { ToolbarSettings(get()) }
	single { MotionSettings(get()) }
	single { ClockSettings(get()) }
	single { SystemPreferences(get()) }
	single { SettingsBackup(get<Context>().defaultSharedPreferences, ApiDisplayPreferencesRemote(get())) }
	single { TelemetryPreferences(get()) }
}
