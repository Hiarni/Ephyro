package org.jellyfin.androidtv.di

import android.content.Context
import androidx.startup.Initializer
import org.jellyfin.androidtv.LogInitializer
import org.jellyfin.androidtv.preference.UserPreferences
import org.koin.android.ext.koin.androidContext
import org.koin.core.KoinApplication
import org.koin.core.context.startKoin

class KoinInitializer : Initializer<KoinApplication> {
	override fun create(context: Context): KoinApplication = startKoin {
		androidContext(context)

		modules(
			androidModule,
			appModule,
			authModule,
			playbackModule,
			preferenceModule,
			utilsModule,
		)
	}.also {
		// Brings the settings of an earlier version up to date before the first screen reads single ones by themselves (UiScale)
		it.koin.get<UserPreferences>()
	}

	override fun dependencies() = listOf(LogInitializer::class.java)
}

