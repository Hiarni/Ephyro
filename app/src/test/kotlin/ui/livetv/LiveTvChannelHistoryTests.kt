package org.jellyfin.androidtv.ui.livetv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.util.UUID

class LiveTvChannelHistoryTests : FunSpec({
	test("changing channels remembers the one before") {
		val history = LiveTvChannelHistory(last = "", previous = "").watch("a").watch("b").watch("c")

		history shouldBe LiveTvChannelHistory(last = "c", previous = "b")
	}

	test("the same channel twice keeps the previous one") {
		val history = LiveTvChannelHistory(last = "", previous = "").watch("a").watch("b").watch("b")

		history shouldBe LiveTvChannelHistory(last = "b", previous = "a")
	}

	test("going back swaps both, so going back again returns") {
		val history = LiveTvChannelHistory(last = "b", previous = "a")

		history.watch(history.previous) shouldBe LiveTvChannelHistory(last = "a", previous = "b")
	}

	test("the repository keeps it, and watching a channel again changes nothing") {
		val a = UUID.randomUUID()
		val b = UUID.randomUUID()
		val repository = LiveTvRepository(FakeLiveTvServer(), liveTvPreferences()) { ChannelSorting(byLastPlayed = false, favoritesFirst = false) }

		repository.watched(a)
		repository.previousChannel shouldBe null

		for (id in listOf(b, b, b)) repository.watched(id)
		repository.lastChannel shouldBe b
		repository.previousChannel shouldBe a
	}

	test("the channels watched last belong to one user, one stored without a user counts for everybody") {
		val stored = mutableMapOf<Any, String>()
		var user: String? = null
		val repository = LiveTvRepository(FakeLiveTvServer(), liveTvPreferences(stored), { user }) { ChannelSorting(byLastPlayed = false, favoritesFirst = false) }
		val (a, b) = List(2) { UUID.randomUUID() }
		repository.watched(a)
		user = "server|mara"
		repository.lastChannel shouldBe a
		repository.watched(b)
		repository.previousChannel shouldBe a

		user = "server|ben"
		repository.lastChannel shouldBe null
		repository.previousChannel shouldBe null
		repository.watched(a)
		repository.lastChannel shouldBe a
		repository.previousChannel shouldBe null
	}
})
