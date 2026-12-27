package org.jellyfin.androidtv.ui.tv.guide

import androidx.lifecycle.viewModelScope
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.ui.livetv.ChannelSorting
import org.jellyfin.androidtv.ui.livetv.FakeLiveTvServer
import org.jellyfin.androidtv.ui.livetv.GuideFilters
import org.jellyfin.androidtv.ui.livetv.LiveTvRepository
import org.jellyfin.androidtv.ui.livetv.liveTvPreferences
import org.jellyfin.androidtv.ui.livetv.tvChannel
import org.jellyfin.androidtv.ui.livetv.tvProgram
import org.jellyfin.androidtv.ui.tv.FakeServer
import org.jellyfin.sdk.model.api.BaseItemDto
import java.time.LocalDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class LiveTvGuideViewModelTests : FunSpec({
	class Page(val scope: TestScope, count: Int = 3, prepare: Page.() -> Unit = {}) {
		var now: LocalDateTime = GUIDE_START
		var options = guideOptions()
		val tv = FakeLiveTvServer().apply { channels = List(count) { tvChannel("Kanal $it") } }
		val server = FakeServer()
		val refresh = DataRefreshService()
		val repository = LiveTvRepository(tv, liveTvPreferences()) { options.sorting }
		val events = mutableListOf<GuideEvent>()
		val model: LiveTvGuideViewModel

		init {
			// Every channel an hour, and an hour, and so on; the first one began before
			tv.programs = tv.channels.flatMap { channel -> List(40) { tvProgram(channel, GUIDE_START.minusMinutes(10).plusHours(it.toLong()), 60, "S$it") } }
			prepare()
			model = LiveTvGuideViewModel(repository, server, refresh, { options }, { now }, StandardTestDispatcher(scope.testScheduler))
			model.viewModelScope.launch { model.events.collect { events += it } }
			model.onResumed()
			settle()
		}

		val state get() = model.state.value
		val cursor get() = model.cursor
		val selected get() = model.selected()?.program?.name

		fun settle(ms: Long = 100) {
			scope.testScheduler.advanceTimeBy(ms)
			scope.testScheduler.runCurrent()
		}

		fun move(vararg moves: GuideMove) = moves.map { model.move(it) }.also { settle() }

		fun program(channel: Int, name: String): BaseItemDto = tv.programs.first { it.channelId == tv.channels[channel].id && it.name == name }
	}

	fun page(name: String, count: Int = 3, prepare: Page.() -> Unit = {}, block: Page.() -> Unit) = test(name) {
		runTest {
			Dispatchers.setMain(StandardTestDispatcher(testScheduler))
			try {
				Page(this, count, prepare).run {
					try {
						block()
					} finally {
						model.viewModelScope.cancel()
						// What it still does on the main thread, before that is gone
						settle()
					}
				}
			} finally {
				Dispatchers.resetMain()
			}
		}
	}

	page("shows all channels and starts at what runs now") {
		state.status shouldBe GuideStatus.READY
		state.rows.map { it.channel } shouldBe tv.channels
		state.channels shouldBe 3
		state.ahead shouldBe false
		selected shouldBe "S0"
	}

	page("starts at the channel watched last", prepare = { repository.watched(tv.channels[2].id) }) {
		cursor.row shouldBe 2
	}

	page("without channels it is empty", count = 0) { state.status shouldBe GuideStatus.EMPTY }

	page("without an answer it says so, and coming back tries again", prepare = { tv.fail = true }) {
		state.status shouldBe GuideStatus.UNREACHABLE
		tv.fail = false
		model.onResumed()
		settle()
		state.status shouldBe GuideStatus.READY
	}

	page("without an answer it asks again by itself while it is shown", prepare = { tv.fail = true }) {
		tv.fail = false
		settle(3_000)
		state.status shouldBe GuideStatus.READY
		selected shouldBe "S0"
	}

	page("programs that did not come are asked for again by itself, but not while the guide is hidden", prepare = { tv.failPrograms = true }) {
		model.onPaused()
		tv.failPrograms = false
		settle(60_000)
		selected shouldBe null
		model.onResumed()
		tv.failPrograms = true
		settle()
		tv.failPrograms = false
		settle(3_000)
		selected shouldBe "S0"
		// All there: it stops asking
		val requests = tv.requests.size
		settle(120_000)
		tv.requests.size shouldBe requests
	}

	page("a key pressed before the channels are there does not lose the channel watched last", prepare = {
		repository.watched(tv.channels[2].id)
		tv.wait = CompletableDeferred()
	}) {
		move(GuideMove.DOWN)
		tv.wait?.complete(Unit)
		settle()
		cursor.row shouldBe 2
	}

	page("the hours before end where the shown ones began, also when they reach now") {
		model.pickDay(1)
		settle()
		var before = state.window.start
		while (state.window.start > GUIDE_START) {
			before = state.window.start
			while (model.question.value == null) move(GuideMove.LEFT)
			model.answer(true)
			settle()
			state.window.start.plusMinutes(cursor.minute.toLong() + 1) shouldBe before
		}
	}

	page("the order by the channel watched last is loaded again after another channel ran", prepare = {
		options = options.copy(sorting = ChannelSorting(byLastPlayed = true, favoritesFirst = false))
		repository.watched(tv.channels[0].id)
	}) {
		val requests = tv.channelRequests
		model.onResumed()
		settle()
		tv.channelRequests shouldBe requests
		repository.watched(tv.channels[2].id)
		model.onResumed()
		settle()
		tv.channelRequests shouldBe requests + 1
	}

	page("programs that did not come are asked for on the next return", prepare = { tv.failPrograms = true }) {
		state.status shouldBe GuideStatus.READY
		state.rows.first().cells?.all { it.program == null } shouldBe true
		tv.failPrograms = false
		model.onResumed()
		settle()
		selected shouldBe "S0"
	}

	page("up and down keep the time, whatever the rows between have") {
		move(GuideMove.RIGHT, GuideMove.RIGHT)
		selected shouldBe "S2"
		val minute = cursor.minute
		move(GuideMove.DOWN, GuideMove.DOWN, GuideMove.UP)
		cursor.row shouldBe 1
		cursor.minute shouldBe minute
		selected shouldBe "S2"
	}

	page("up from the first channel leads out, but not while the key is held") {
		model.move(GuideMove.UP) shouldBe false
		model.move(GuideMove.UP, held = true) shouldBe true
		move(GuideMove.DOWN)
		model.move(GuideMove.UP) shouldBe true
	}

	page("pages stop at the ends") {
		model.move(GuideMove.PAGE_DOWN, page = 6)
		cursor.row shouldBe 2
		model.move(GuideMove.PAGE_UP, page = 6)
		cursor.row shouldBe 0
	}

	page("left of the first program is the channel") {
		move(GuideMove.LEFT)
		cursor.onChannel shouldBe true
		selected shouldBe "S0"
		move(GuideMove.LEFT, GuideMove.RIGHT)
		cursor.onChannel shouldBe false
		selected shouldBe "S0"
	}

	page("after the last program it asks for the next hours") {
		repeat(9) { move(GuideMove.RIGHT) }
		selected shouldBe "S9"
		model.move(GuideMove.RIGHT, held = true)
		model.question.value shouldBe null
		move(GuideMove.RIGHT)
		model.question.value shouldBe GuideQuestion.NEXT

		model.answer(true)
		model.answer(false)
		settle()
		state.window.start shouldBe GUIDE_START.plusHours(9)
		state.ahead shouldBe true
		selected shouldBe "S9"
	}

	page("no leads to the channel, yes to the hours before") {
		repeat(10) { move(GuideMove.RIGHT) }
		model.answer(true)
		settle()
		move(GuideMove.LEFT)
		model.question.value shouldBe GuideQuestion.PREVIOUS
		model.answer(false)
		cursor.onChannel shouldBe true

		move(GuideMove.RIGHT, GuideMove.LEFT)
		model.answer(true)
		settle()
		state.window.start shouldBe GUIDE_START
		state.ahead shouldBe false
		selected shouldBe "S9"
	}

	page("an open guide moves on with the time, but not while something later is selected") {
		val start = state.window.start
		now = GUIDE_START.plusMinutes(20)
		settle(60_000)
		model.minute.value shouldBe 20
		state.window.start shouldBe start

		repeat(3) { move(GuideMove.RIGHT) }
		now = GUIDE_START.plusMinutes(31)
		settle(60_000)
		state.window.start shouldBe start

		repeat(3) { move(GuideMove.LEFT) }
		settle(60_000)
		state.window.start shouldBe now
		model.minute.value shouldBe 0
		state.status shouldBe GuideStatus.READY

		// Hidden nothing happens
		model.onPaused()
		now = GUIDE_START.plusMinutes(90)
		settle(120_000)
		state.window.start shouldBe GUIDE_START.plusMinutes(31)
	}

	page("another day, and back to now") {
		model.pickDay(1)
		settle()
		state.ahead shouldBe true
		selected shouldBe "S24"
		model.reset()
		settle()
		state.ahead shouldBe false
		selected shouldBe "S0"
	}

	page("many channels: only the batches near the screen are asked for", count = 200) {
		tv.requests.map { it.channels.size } shouldContainExactly listOf(75)
		state.rows[74].cells?.isNotEmpty() shouldBe true
		state.rows[75].cells shouldBe null

		model.onVisible(58, 65)
		settle()
		tv.requests.map { it.channels.size } shouldContainExactly listOf(75, 75)
		state.rows[75].cells?.isNotEmpty() shouldBe true
		state.rows[150].cells shouldBe null

		model.onVisible(0, 7)
		settle()
		tv.requests.size shouldBe 2
	}

	page("the selection keeps its place while its programs load", count = 200) {
		move(GuideMove.RIGHT, GuideMove.RIGHT)
		model.move(GuideMove.PAGE_DOWN, page = 180)
		selected shouldBe null
		model.onVisible(176, 183)
		settle()
		selected shouldBe "S2"
	}

	page("a filter keeps only channels with a match, and asks for fewer hours", prepare = {
		val sports = tv.programs.first { it.channelId == tv.channels[1].id && it.name == "S1" }
		tv.programs = tv.programs.map { if (it.id == sports.id) it.copy(isSports = true) else it }
		options = guideOptions(filters = mockk<GuideFilters> {
			every { this@mockk.any() } returns true
			every { passesFilter(any()) } answers { firstArg<BaseItemDto>().isSports == true }
		})
	}) {
		state.window.hours shouldBe 4
		state.rows.map { it.channel } shouldContainExactly listOf(tv.channels[1])
		state.channels shouldBe 3
		state.status shouldBe GuideStatus.READY
	}

	page("closing the options loads only when something changed") {
		model.onOptionsClosed()
		settle()
		tv.channelRequests shouldBe 1
		tv.requests.size shouldBe 1

		options = guideOptions(badges = emptySet())
		model.onOptionsClosed()
		settle()
		tv.channelRequests shouldBe 1
		tv.requests.size shouldBe 2

		options = guideOptions(badges = emptySet(), favoritesFirst = true)
		model.onOptionsClosed()
		settle()
		tv.channelRequests shouldBe 2
	}

	page("coming back soon keeps everything, after half an hour it loads anew") {
		move(GuideMove.DOWN)
		model.onResumed()
		settle()
		tv.requests.size shouldBe 1
		cursor.row shouldBe 1

		now = GUIDE_START.plusMinutes(31)
		model.onResumed()
		settle()
		tv.requests.size shouldBe 2
		state.window.start shouldBe now
	}

	page("the header follows once the selection rests, then with everything about it") {
		val full = program(0, "S2").copy(overview = "Text")
		server.put(full)
		settle(500)
		move(GuideMove.RIGHT)
		move(GuideMove.RIGHT)
		model.details.value?.program?.name shouldBe "S0"
		settle(500)
		model.details.value?.program shouldBe full
		server.requests.count { it == "item" } shouldBe 2
	}

	page("a favorite shows everywhere") {
		val channel = tv.channels[0].id
		settle(500)
		model.toggleFavorite(channel)
		settle()
		state.rows[0].channel.userData?.isFavorite shouldBe true
		model.details.value?.channel?.userData?.isFavorite shouldBe true
		repository.channel(channel)?.userData?.isFavorite shouldBe true

		model.toggleFavorite(channel)
		settle()
		server.requests.filter { it.startsWith("favorite") } shouldContainExactly listOf("favorite true", "favorite false")
	}

	page("a favorite the server refuses says so") {
		server.failing = "favorite true"
		model.toggleFavorite(tv.channels[0].id)
		settle()
		events shouldContainExactly listOf(GuideEvent.Message(R.string.favorite_change_failed))
		state.rows[0].channel.userData?.isFavorite shouldBe null
	}

	page("a recording shows in the guide") {
		val program = program(0, "S1")
		server.put(program.copy(timerId = "t"))
		model.record(program.id)
		settle()
		events shouldContainExactly listOf(GuideEvent.Message(R.string.msg_set_to_record), GuideEvent.Done(program.id))
		state.rows[0].cells?.get(1)?.recording shouldBe GuideRecording.PROGRAM
	}

	page("a refused recording keeps the window open") {
		server.failing = "record"
		model.record(program(0, "S1").id)
		settle()
		events shouldContainExactly listOf(GuideEvent.Message(R.string.recording_change_failed))
	}

	page("a series recording loads the programs again and keeps the selection") {
		val program = program(1, "S3")
		server.put(program.copy(seriesTimerId = "s"))
		move(GuideMove.DOWN, GuideMove.RIGHT, GuideMove.RIGHT, GuideMove.RIGHT)
		model.recordSeries(program.id)
		tv.programs = tv.programs.map { if (it.channelId == program.channelId) it.copy(seriesTimerId = "s") else it }
		settle(10_000)
		tv.requests.size shouldBe 2
		state.rows[1].cells?.all { it.program == null || it.recording == GuideRecording.SERIES } shouldBe true
		cursor.row shouldBe 1
		selected shouldBe "S3"
	}

	page("cancelling tells the other pages") {
		val program = program(0, "S1")
		server.put(program)
		model.cancelRecording(program.id, "t")
		settle()
		server.requests shouldContain "cancel t"
		refresh.lastDeletedItemId shouldBe program.id
	}

	page("coming back after a change loads the channels, even when a player loaded them meanwhile") {
		tv.channels = tv.channels.reversed()
		repository.invalidate()
		scope.backgroundScope.launch { repository.loadChannels() }
		settle()
		state.rows.first().channel shouldBe tv.channels.last()

		model.onResumed()
		settle()
		state.rows.map { it.channel } shouldBe tv.channels
		val requests = tv.channelRequests
		model.onResumed()
		settle()
		tv.channelRequests shouldBe requests
	}

	page("a new order is not lost when another day is picked before it came") {
		options = guideOptions(favoritesFirst = true)
		tv.channels = tv.channels.reversed()
		tv.wait = CompletableDeferred()
		model.onOptionsClosed()
		settle()
		tv.wait = null
		model.pickDay(1)
		settle()
		state.rows.map { it.channel } shouldBe tv.channels
	}

	page("programs stay when loading them again fails") {
		val program = program(0, "S1")
		server.put(program.copy(seriesTimerId = "s"))
		model.recordSeries(program.id)
		tv.failPrograms = true
		settle(10_000)
		// Asked again for the series, and then twice because nothing came
		tv.requests.size shouldBe 4
		selected shouldBe "S0"
		state.rows[2].cells?.first()?.program?.name shouldBe "S0"
	}

	val onlySports = mockk<GuideFilters> {
		every { this@mockk.any() } returns true
		every { passesFilter(any()) } answers { firstArg<BaseItemDto>().isSports == true }
	}

	page("with a filter the channels stay when loading them again fails", prepare = {
		tv.programs = tv.programs.map { if (it.channelId == tv.channels[1].id) it.copy(isSports = true) else it }
		options = guideOptions(filters = onlySports)
	}) {
		val program = program(1, "S1")
		server.put(program.copy(seriesTimerId = "s"))
		model.recordSeries(program.id)
		tv.failPrograms = true
		settle(10_000)
		state.rows.map { it.channel } shouldContainExactly listOf(tv.channels[1])
		state.status shouldBe GuideStatus.READY
	}

	page("with a filter a server that does not answer is not an empty guide", prepare = {
		tv.failPrograms = true
		options = guideOptions(filters = onlySports)
	}) {
		state.status shouldBe GuideStatus.UNREACHABLE
	}

	page("a filter without a match does not lose the channel") {
		move(GuideMove.DOWN, GuideMove.DOWN)
		options = guideOptions(filters = onlySports)
		model.onOptionsClosed()
		settle()
		state.status shouldBe GuideStatus.EMPTY
		options = guideOptions()
		model.onOptionsClosed()
		settle()
		cursor.row shouldBe 2
	}

	page("while one recording is still being looked up another one can be changed") {
		val first = program(0, "S1")
		val second = program(1, "S1")
		// Not known to the server: it is asked again, with pauses
		model.record(first.id)
		settle()
		model.record(first.id)
		model.record(second.id)
		settle()
		events.filterIsInstance<GuideEvent.Done>() shouldContainExactly listOf(GuideEvent.Done(first.id), GuideEvent.Done(second.id))
	}

	page("the text of a program stays while it is asked for again") {
		val program = program(0, "S0")
		server.put(program.copy(overview = "Text"))
		move(GuideMove.RIGHT, GuideMove.LEFT)
		settle(500)
		model.details.value?.program?.overview shouldBe "Text"
		server.failing = "item"
		model.toggleFavorite(tv.channels[0].id)
		settle(1_000)
		model.details.value?.program?.overview shouldBe "Text"
		model.details.value?.channel?.userData?.isFavorite shouldBe true
	}
})
