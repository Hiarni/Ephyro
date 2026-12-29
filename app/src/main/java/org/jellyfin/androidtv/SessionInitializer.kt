package org.jellyfin.androidtv

import android.content.Context
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.startup.AppInitializer
import androidx.startup.Initializer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.di.KoinInitializer
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.navigation.StartView
import org.jellyfin.androidtv.ui.tv.home.homeRowSettings
import org.jellyfin.androidtv.ui.tv.home.readHomeListsAhead

@Suppress("unused")
class SessionInitializer : Initializer<Unit> {
	override fun create(context: Context) {
		val koin = AppInitializer.getInstance(context)
			.initializeComponent(KoinInitializer::class.java)
			.koin

		// Restore system session
		ProcessLifecycleOwner.get().lifecycleScope.launch(Dispatchers.IO) {
			koin.get<SessionRepository>().restoreSession(destroyOnly = false)

			val userPreferences = koin.get<UserPreferences>()
			if (userPreferences[UserPreferences.startView] == StartView.HOME)
				readHomeListsAhead(homeRowSettings(koin.get(), userPreferences, koin.get()), koin.get())
		}
	}

	override fun dependencies() = listOf(KoinInitializer::class.java)
}
