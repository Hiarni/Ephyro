package org.jellyfin.androidtv.data.service

import androidx.compose.ui.graphics.ImageBitmap
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundServiceTests : FunSpec({
	lateinit var scheduler: TestCoroutineScheduler
	lateinit var service: BackgroundService
	val bitmaps = HashMap<String, ImageBitmap>()
	val loadTimes = HashMap<String, Long>()
	val finished = ArrayList<String>()
	val uncancellable = HashSet<String>()

	fun bitmap(url: String) = bitmaps.getOrPut(url) { mockk(name = url) }

	/** Runs everything due within [ms] of virtual time. */
	fun advance(ms: Long) {
		scheduler.advanceTimeBy(ms)
		scheduler.runCurrent()
	}

	beforeTest {
		scheduler = TestCoroutineScheduler()
		Dispatchers.setMain(StandardTestDispatcher(scheduler))
		bitmaps.clear()
		loadTimes.clear()
		finished.clear()
		uncancellable.clear()
		service = BackgroundService(mockk(), mockk(), mockk(), mockk(), mockk())
		// A dispatcher of its own, like IO next to Main: withContext really switches, as in the app
		service.loadDispatcher = StandardTestDispatcher(scheduler)
		// Far from 0, so the first picture is not held back by the transition delay
		service.clock = { 1_000_000L + scheduler.currentTime }
		service.loadBackdrop = { url, _, _ ->
			// Decoding or blurring that already runs cannot be stopped: such a load ends even when cancelled
			if (url in uncancellable) withContext(NonCancellable) { delay(loadTimes[url] ?: 0L) }
			else delay(loadTimes[url] ?: 0L)
			finished += url
			bitmap(url)
		}
	}

	afterTest { Dispatchers.resetMain() }

	test("the first backdrop shows as soon as it is loaded") {
		loadTimes["a"] = 100
		service.loadBackgrounds(setOf("a"), 320, blur = false)
		advance(50)
		service.currentBackground.value.shouldBeNull()
		advance(100)
		service.currentBackground.value shouldBeSameInstanceAs bitmap("a")
	}

	test("a newer item wins over a slower older one, the older load is cancelled") {
		loadTimes["slow"] = 500
		loadTimes["fast"] = 100
		service.loadBackgrounds(setOf("slow"), 320, blur = false)
		advance(50)
		service.loadBackgrounds(setOf("fast"), 320, blur = false)
		advance(2_000)
		service.currentBackground.value shouldBeSameInstanceAs bitmap("fast")
		finished shouldContainExactly listOf("fast")
	}

	test("a load that cannot be cancelled any more and ends after a newer item never shows its picture") {
		loadTimes["slow"] = 500
		loadTimes["fast"] = 100
		uncancellable += "slow"
		val shown = ArrayList<ImageBitmap?>()
		service.loadBackgrounds(setOf("slow"), 320, blur = false)
		advance(50)
		service.loadBackgrounds(setOf("fast"), 320, blur = false)
		repeat(40) {
			advance(50)
			shown += service.currentBackground.value
		}
		finished shouldContainExactly listOf("fast", "slow")
		shown shouldNotContain bitmap("slow")
		service.currentBackground.value shouldBeSameInstanceAs bitmap("fast")
	}

	test("holding a key through many items ends on the last one, never on one before") {
		repeat(20) { index ->
			loadTimes["item$index"] = 30L + (index * 37L) % 90L
			service.loadBackgrounds(setOf("item$index"), 320, blur = false)
			advance(40)
		}
		advance(2_000)
		service.currentBackground.value shouldBeSameInstanceAs bitmap("item19")
	}

	test("the background changes at most every 800 ms, to the latest picture") {
		service.loadBackgrounds(setOf("a"), 320, blur = false)
		advance(1)
		service.currentBackground.value shouldBeSameInstanceAs bitmap("a")

		service.loadBackgrounds(setOf("b"), 320, blur = false)
		advance(100)
		service.loadBackgrounds(setOf("c"), 320, blur = false)
		advance(100)
		// Still within 800 ms of the first change
		service.currentBackground.value shouldBeSameInstanceAs bitmap("a")
		advance(700)
		service.currentBackground.value shouldBeSameInstanceAs bitmap("c")
	}

	test("clearing while a backdrop loads keeps the background empty") {
		loadTimes["a"] = 200
		service.loadBackgrounds(setOf("a"), 320, blur = false)
		advance(50)
		service.clearBackgrounds()
		advance(2_000)
		service.currentBackground.value.shouldBeNull()
		finished.isEmpty() shouldBe true
	}

	test("several backdrops start a slideshow that moves on after 30 s") {
		loadTimes["b"] = 100
		service.loadBackgrounds(linkedSetOf("a", "b"), 320, blur = false)
		advance(1)
		service.currentBackground.value shouldBeSameInstanceAs bitmap("a")
		advance(1_000)
		service.currentBackground.value shouldBeSameInstanceAs bitmap("a")
		advance(BackgroundService.SLIDESHOW_DURATION.inWholeMilliseconds)
		service.currentBackground.value shouldBeSameInstanceAs bitmap("b")
	}

	test("the same backdrops again neither reload nor restart") {
		service.loadBackgrounds(setOf("a"), 320, blur = false)
		advance(1)
		service.loadBackgrounds(setOf("a"), 320, blur = false)
		advance(1)
		finished shouldContainExactly listOf("a")
	}
})
