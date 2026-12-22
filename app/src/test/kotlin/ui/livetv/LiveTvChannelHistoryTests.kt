package org.jellyfin.androidtv.ui.livetv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.preference.SystemPreferences
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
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

	test("both players store it through TvManager") {
		val a = UUID.randomUUID()
		val b = UUID.randomUUID()
		val stored = mutableMapOf<Any, String>()
		val preferences = mockk<SystemPreferences> {
			for (preference in listOf(SystemPreferences.liveTvLastChannel, SystemPreferences.liveTvPrevChannel)) {
				every { get(preference) } answers { stored[preference].orEmpty() }
				every { set(preference, any()) } answers { stored[preference] = secondArg() }
			}
		}
		startKoin { modules(module { single { preferences } }) }

		try {
			TvManager.setLastLiveTvChannel(a)
			TvManager.getPrevLiveTvChannel() shouldBe null

			for (id in listOf(b, b, b)) TvManager.setLastLiveTvChannel(id)
			TvManager.getLastLiveTvChannel() shouldBe b
			TvManager.getPrevLiveTvChannel() shouldBe a
		} finally {
			stopKoin()
		}
	}
})
