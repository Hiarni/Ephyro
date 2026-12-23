package org.jellyfin.androidtv

import android.app.Application
import android.content.Context
import org.jellyfin.androidtv.telemetry.TelemetryService
import org.jellyfin.androidtv.util.AppTimeZone
import org.jellyfin.androidtv.util.applyStoredAppTheme

class JellyfinApplication : Application() {
	override fun attachBaseContext(base: Context?) {
		super.attachBaseContext(base)
		// Before anything reads the time zone, the SDK keeps the first one it sees
		AppTimeZone.install(this)
		TelemetryService.init(this)
	}

	override fun onCreate() {
		super.onCreate()
		AppTimeZone.keep(this)
		applyStoredAppTheme(this)
	}
}
