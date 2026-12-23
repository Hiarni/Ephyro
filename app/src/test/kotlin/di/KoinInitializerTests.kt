package org.jellyfin.androidtv.di

import android.content.Context
import android.content.SharedPreferences
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.util.UiScale
import org.koin.core.context.stopKoin

class KoinInitializerTests : FunSpec({
	fun context(stored: MutableMap<String, Any>): Context {
		val editor = mockk<SharedPreferences.Editor>(relaxed = true)
		every { editor.putInt(any(), any()) } answers { stored[firstArg()] = secondArg<Int>(); editor }
		val preferences = mockk<SharedPreferences>(relaxed = true)
		every { preferences.contains(any()) } answers { firstArg<String>() in stored }
		every { preferences.getInt(any(), any()) } answers { stored[firstArg()] as Int? ?: secondArg() }
		every { preferences.edit() } returns editor
		return mockk<Context>(relaxed = true) {
			every { applicationContext } returns this@mockk
			every { getSharedPreferences(any(), any()) } returns preferences
		}
	}

	afterTest { stopKoin() }

	test("the first screen after an update already has the size it had before") {
		val context = context(mutableMapOf("store_version" to 11))
		KoinInitializer().create(context)
		UiScale.current(context) shouldBe 100
	}

	test("a fresh install starts with the size Ephyro ships") {
		val context = context(mutableMapOf())
		KoinInitializer().create(context)
		UiScale.current(context) shouldBe 75
	}
})
