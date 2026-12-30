package org.jellyfin.androidtv.ui.search

import android.content.SharedPreferences
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk

private fun stored(values: MutableMap<String, String>): SharedPreferences {
	val editor = mockk<SharedPreferences.Editor>(relaxed = true)
	every { editor.putString(any(), any()) } answers { values[firstArg()] = secondArg(); editor }
	every { editor.remove(any()) } answers { values.remove(firstArg<String>()); editor }
	return mockk {
		every { getString(any(), null) } answers { values[firstArg()] }
		every { all } answers { values.toMap() }
		every { edit() } returns editor
	}
}

class SearchHistoryTests : FunSpec({
	test("newest first, each once whatever its case, the last eight") {
		val history = SearchHistory(stored(mutableMapOf())) { "me" }
		history.read() shouldBe emptyList()
		listOf("one", " two ", "One", "  ", "three\nfour").forEach(history::add)
		history.read() shouldBe listOf("three four", "One", "two")
		(1..10).forEach { history.add("$it") }
		history.read() shouldBe (10 downTo 3).map { "$it" }
	}

	test("a removed account takes its searches along, a removed server those of all its accounts") {
		val values = mutableMapOf("s1|a" to "one", "s1|b" to "two", "s2|a" to "three")
		val history = SearchHistory(stored(values)) { null }
		history.forget("s1|a")
		values.keys shouldBe setOf("s1|b", "s2|a")
		history.forget("s1")
		values.keys shouldBe setOf("s2|a")
	}

	test("every account has its own, nobody signed in has none") {
		val values = mutableMapOf<String, String>()
		var owner: String? = "me"
		val history = SearchHistory(stored(values)) { owner }
		history.add("mine")
		owner = "you"
		history.read() shouldBe emptyList()
		history.add("yours")
		history.clear()
		owner = "me"
		history.read() shouldBe listOf("mine")
		owner = null
		history.add("nobody")
		history.read() shouldBe emptyList()
		values.keys shouldBe setOf("me")
	}
})
