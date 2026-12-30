package org.jellyfin.androidtv.util

import android.content.Context
import android.net.wifi.WifiManager
import androidx.core.content.getSystemService
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import timber.log.Timber

/**
 * Keeps the Wi-Fi awake while the app is on the screen. After a few seconds without traffic it goes to sleep otherwise, and
 * every answer to the next press takes up to 150 ms instead of 3 (measured on a Fire TV): a page or a film needs several.
 */
class WifiAwake(context: Context) : DefaultLifecycleObserver {
	// Newer versions of Android take it for the mode with low latency, which is what it is for
	@Suppress("DEPRECATION")
	private val lock = context.applicationContext.getSystemService<WifiManager>()
		?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Ephyro")
		?.apply { setReferenceCounted(false) }

	override fun onStart(owner: LifecycleOwner) = change { acquire() }

	override fun onStop(owner: LifecycleOwner) = change { release() }

	// Only makes things faster: a device that refuses works as before
	private fun change(block: WifiManager.WifiLock.() -> Unit) {
		runCatching { lock?.block() }.onFailure { Timber.w(it, "Unable to change the Wi-Fi lock") }
	}
}
