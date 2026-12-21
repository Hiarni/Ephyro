package org.jellyfin.androidtv

import android.app.Application
import android.content.Context
import androidx.startup.Initializer
import org.jellyfin.androidtv.util.perf.installFrameStats
import timber.log.Timber

class LogInitializer : Initializer<Unit> {
	override fun create(context: Context) {
		// Enable improved logging for leaking resources
		// https://wh0.github.io/2020/08/12/closeguard.html
		if (BuildConfig.DEBUG) {
			try {
				Class.forName("dalvik.system.CloseGuard")
					.getMethod("setEnabled", Boolean::class.javaPrimitiveType)
					.invoke(null, true)
			} catch (e: ReflectiveOperationException) {
				@Suppress("TooGenericExceptionThrown")
				throw RuntimeException(e)
			}
		}

		// Initialize the logging library
		Timber.plant(Timber.DebugTree())
		Timber.i("Debug tree planted")

		// Measure frame rates in debug builds, so performance changes can be compared with numbers
		if (BuildConfig.DEBUG) (context.applicationContext as? Application)?.let(::installFrameStats)
	}

	override fun dependencies() = emptyList<Class<out Initializer<*>>>()
}
