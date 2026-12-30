package org.jellyfin.androidtv.util

import android.content.Context
import android.net.wifi.WifiManager
import io.kotest.core.spec.style.FunSpec
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder

class WifiAwakeTests : FunSpec({
	fun context(wifi: WifiManager?) = mockk<Context> {
		every { applicationContext } returns this
		every { getSystemService(WifiManager::class.java) } returns wifi
		every { getSystemServiceName(WifiManager::class.java) } returns Context.WIFI_SERVICE
		every { getSystemService(Context.WIFI_SERVICE) } returns wifi
	}

	test("the Wi-Fi stays awake as long as the app is on the screen") {
		val lock = mockk<WifiManager.WifiLock>(relaxed = true)
		val awake = WifiAwake(context(mockk { every { createWifiLock(any<Int>(), any()) } returns lock }))
		verify(exactly = 0) { lock.acquire() }
		awake.onStart(mockk())
		awake.onStop(mockk())
		verifyOrder {
			lock.acquire()
			lock.release()
		}
	}

	test("a device without Wi-Fi or that refuses the lock works as before") {
		WifiAwake(context(null)).run {
			onStart(mockk())
			onStop(mockk())
		}
		val lock = mockk<WifiManager.WifiLock>(relaxed = true) { every { acquire() } throws UnsupportedOperationException() }
		WifiAwake(context(mockk { every { createWifiLock(any<Int>(), any()) } returns lock })).onStart(mockk())
	}
})
