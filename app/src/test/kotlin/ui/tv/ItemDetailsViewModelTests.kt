package org.jellyfin.androidtv.ui.tv

import androidx.lifecycle.viewModelScope
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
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
import org.jellyfin.androidtv.data.repository.ItemAhead
import org.jellyfin.androidtv.ui.livetv.toProgram
import org.jellyfin.androidtv.ui.tv.details.DETAIL_RETURN_DELAY_MS
import org.jellyfin.androidtv.ui.tv.details.DetailArguments
import org.jellyfin.androidtv.ui.tv.details.DetailEvent
import org.jellyfin.androidtv.ui.tv.details.DetailServer
import org.jellyfin.androidtv.ui.tv.details.FilePlayback
import org.jellyfin.androidtv.ui.tv.details.FilePlaybackMethod
import org.jellyfin.androidtv.ui.tv.details.ItemDetailsViewModel
import org.jellyfin.androidtv.ui.tv.details.PlaybackAnswer
import org.jellyfin.androidtv.ui.tv.details.SCHEDULE_DELAY_MS
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import org.jellyfin.sdk.model.api.TimerInfoDto
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

internal class FakeServer : DetailServer {
	val items = mutableMapOf<UUID, BaseItemDto>()
	val requests = mutableListOf<String>()
	var fail = false
	var unknown: Exception = IOException("no item")

	/** Only this request fails. */
	var failing: String? = null
	var wait: CompletableDeferred<Unit>? = null

	/** Only what is next takes that long. */
	var waitNext: CompletableDeferred<Unit>? = null
	var current: BaseItemDto? = null
	var next: BaseItemDto? = null
	var before: UUID? = null
	var trailers = emptyList<BaseItemDto>()
	var timer = SeriesTimerInfoDto(id = UUID.randomUUID().toString(), name = "Serie")
	var planned = emptyList<TimerInfoDto>()

	private suspend fun ask(what: String) {
		requests += what
		wait?.await()
		if (fail || what == failing) throw IOException(what)
	}

	val playbacks = mutableMapOf<String, FilePlayback>()

	override suspend fun playback(item: BaseItemDto, source: String): FilePlayback? {
		ask("playback")
		return playbacks[source]
	}

	fun put(item: BaseItemDto) = item.also { items[it.id] = it }

	override suspend fun item(id: UUID): BaseItemDto {
		ask("item")
		return items[id] ?: throw unknown
	}

	override suspend fun currentProgram(id: UUID) = current.also { ask("channel") }
	override suspend fun program(id: UUID): BaseItemDto {
		ask("program")
		return items.getValue(id)
	}

	override suspend fun nextUp(series: UUID): BaseItemDto? {
		ask("next")
		waitNext?.await()
		return next
	}

	var seasonList = emptyList<BaseItemDto>()

	override suspend fun seasons(series: UUID) = seasonList.also { ask("seasons") }
	override suspend fun previousEpisode(series: UUID, episode: UUID) = before.also { ask("previous") }
	override suspend fun localTrailers(id: UUID) = trailers.also { ask("trailers") }
	override suspend fun setFavorite(id: UUID, favorite: Boolean): UserItemDataDto {
		ask("favorite $favorite")
		return detailUserData(favorite = favorite)
	}

	override suspend fun setWatchlist(id: UUID, marked: Boolean): UserItemDataDto {
		ask("watchlist $marked")
		return detailUserData().copy(likes = true.takeIf { marked })
	}

	override suspend fun setPlayed(id: UUID, played: Boolean): UserItemDataDto {
		ask("played $played")
		return detailUserData(played = played)
	}

	val deleted = mutableListOf<UUID>()

	override suspend fun delete(id: UUID) {
		ask("delete")
		deleted += id
	}

	override suspend fun seriesTimer(id: String): SeriesTimerInfoDto {
		ask("timer")
		return timer
	}

	override suspend fun timers(seriesTimer: String) = planned.also { ask("timers") }
	override suspend fun record(program: UUID) = ask("record")
	override suspend fun recordSeries(program: UUID) = ask("recordSeries")
	override suspend fun cancelTimer(id: String) = ask("cancel $id")
	override suspend fun cancelSeriesTimer(id: String) = ask("cancelSeries $id")
	override suspend fun saveSeriesTimer(timer: SeriesTimerInfoDto) {
		ask("save")
		this.timer = timer
	}
}

@OptIn(ExperimentalCoroutinesApi::class)
class ItemDetailsViewModelTests : FunSpec({
	class Page(val scope: TestScope, val server: FakeServer, arguments: DetailArguments, before: Page.(ItemAhead) -> Unit = {}) {
		val refresh = DataRefreshService()
		val now: Instant get() = Instant.ofEpochMilli(scope.testScheduler.currentTime)
		val ahead = ItemAhead(scope.backgroundScope, { "me" }, refresh, { now }) { server.item(it) }
		val model = run {
			before(ahead)
			ItemDetailsViewModel(arguments, server, refresh, { "Text ${it.prePaddingSeconds}" }, ahead, { now })
		}
		val events = mutableListOf<DetailEvent>()

		init {
			model.viewModelScope.launch { model.events.collect { events += it } }
			settle()
		}

		val state get() = requireNotNull(model.state.value)
		val item get() = state.item

		fun settle(ms: Long = 100) {
			scope.testScheduler.advanceTimeBy(ms)
			scope.testScheduler.runCurrent()
		}

		fun comeBack() {
			model.onResumed()
			settle(DETAIL_RETURN_DELAY_MS + 100)
		}

		/** [block] on the server, then what the player reports. */
		fun play(last: BaseItemDto? = null) {
			settle(60_000)
			refresh.lastPlayback = now
			refresh.lastPlayedItem = last
			server.requests.clear()
			settle(5_000)
		}
	}

	fun page(arguments: FakeServer.() -> DetailArguments, before: Page.(ItemAhead) -> Unit = {}, block: Page.() -> Unit) = runTest {
		Dispatchers.setMain(StandardTestDispatcher(testScheduler))
		val server = FakeServer()
		val page = Page(this, server, server.arguments(), before)
		try {
			page.block()
		} finally {
			page.model.viewModelScope.cancel()
			Dispatchers.resetMain()
		}
	}

	fun page(item: BaseItemDto, block: Page.() -> Unit) = page({ DetailArguments(put(item).id) }, block = block)

	/** The page of [item], whose card had the focus for [rested] ms before. */
	fun pageAfterRest(item: BaseItemDto, rested: Long, then: FakeServer.() -> Unit = {}, block: Page.() -> Unit) =
		page({ DetailArguments(put(item).id) }, { ahead ->
			ahead.onRest(item)
			settle(rested)
			server.then()
		}, block)

	val movie = detailItem(BaseItemKind.MOVIE)
	val series = detailItem(BaseItemKind.SERIES)
	val episode = detailItem(BaseItemKind.EPISODE, "1").copy(seriesId = series.id)

	test("the title of the card with the focus is there at once, without another request") {
		pageAfterRest(movie, rested = 500, then = { wait = CompletableDeferred() }) {
			item shouldBe movie
			server.requests shouldContainExactly listOf("item")
		}
	}

	test("a title still on its way is waited for, not asked for twice") {
		val answer = CompletableDeferred<Unit>()
		page({ wait = answer; DetailArguments(put(movie).id) }, { ahead -> ahead.onRest(movie); settle(500) }) {
			model.state.value.shouldBeNull()
			answer.complete(Unit)
			settle()
			item shouldBe movie
			server.requests shouldContainExactly listOf("item")
		}
	}

	test("a title loaded a while ago shows at once and is checked") {
		val watched = movie.copy(userData = detailUserData(played = true))
		pageAfterRest(movie, rested = 30_000, then = { put(watched) }) {
			item shouldBe watched
			server.requests shouldContainExactly listOf("item", "item")
		}
	}

	test("a title loaded ahead that failed is asked for again") {
		page({ failing = "item"; DetailArguments(put(movie).id) }, { ahead -> ahead.onRest(movie); settle(500); server.failing = null }) {
			item shouldBe movie
		}
	}

	test("a title that cannot be loaded says so and leads back at once") {
		page({ DetailArguments(UUID.randomUUID()) }) {
			model.state.value.shouldBeNull()
			events shouldContainExactly listOf(DetailEvent.Message(R.string.title_load_failed), DetailEvent.Leave)
		}
	}

	test("albums and playlists open their own page") {
		val album = detailItem(BaseItemKind.MUSIC_ALBUM)
		page(album) {
			model.state.value.shouldBeNull()
			events shouldContainExactly listOf(DetailEvent.OpenTrackList(album.id))
		}
	}

	test("how the files play is only asked when it is shown, and again after a return") {
		val versions = listOf(detailSource("a"), detailSource("b"))
		page(movie.copy(mediaSources = versions)) {
			server.playbacks["a"] = FilePlayback(FilePlaybackMethod.DIRECT)
			server.requests shouldContainExactly listOf("item")
			model.loadPlayback()
			settle(100)
			model.playback.value shouldBe mapOf(
				"a" to PlaybackAnswer(FilePlayback(FilePlaybackMethod.DIRECT)),
				"b" to PlaybackAnswer(null),
			)
			server.playbacks["b"] = FilePlayback(FilePlaybackMethod.REPACKED)
			comeBack()
			model.playback.value["b"] shouldBe PlaybackAnswer(FilePlayback(FilePlaybackMethod.REPACKED))
		}
	}

	test("a server that does not answer leaves the playback unknown") {
		page(movie.copy(mediaSources = listOf(detailSource("a")))) {
			server.failing = "playback"
			model.loadPlayback()
			settle(100)
			model.playback.value shouldBe mapOf("a" to PlaybackAnswer(null))
		}
	}

	test("the title does not wait for the next episode") {
		page({
			next = episode
			DetailArguments(put(series).id)
		}) {
			state.nextUp shouldBe episode
			server.requests shouldContainExactly listOf("item", "next", "seasons")
		}
	}

	test("the episode before is found") {
		val before = UUID.randomUUID()
		page({
			this.before = before
			DetailArguments(put(episode).id)
		}) { state.previous shouldBe before }
	}

	test("a recording the guide does not know opens with what its timer says") {
		val channel = UUID.randomUUID()
		val timer = TimerInfoDto(id = UUID.randomUUID().toString(), name = "Film", channelId = channel)
		val program = requireNotNull(timer.toProgram())
		program.channelId shouldBe channel
		page({
			unknown = InvalidStatusException(404)
			DetailArguments(program.id, channelId = channel, program = program)
		}) {
			item.name shouldBe "Film"
			item.timerId shouldBe timer.id
			events.shouldBeEmpty()
		}
	}

	test("a channel shows what is on, with the times of the guide") {
		val channel = UUID.randomUUID()
		val start = LocalDateTime.of(2026, 12, 23, 20, 15)
		val program = detailItem(BaseItemKind.PROGRAM).copy(startDate = start, endDate = start.plusHours(1), runTimeTicks = 5)
		page({
			put(program.copy(startDate = null, endDate = null, runTimeTicks = null))
			current = program
			DetailArguments(null, channelId = channel)
		}) {
			item.parentId shouldBe channel
			item.endDate shouldBe start.plusHours(1)
			item.runTimeTicks shouldBe 5
			state.program shouldBe program
		}
	}

	test("a channel without anything on leads back instead of crashing") {
		page({ DetailArguments(null, channelId = UUID.randomUUID()) }) { events shouldContainExactly listOf(DetailEvent.Leave) }
	}

	test("back from the player the position is new and the button gets the focus") {
		page(movie) {
			play()
			server.put(movie.copy(userData = detailUserData(minutes = 7)))
			comeBack()
			item.userData?.playbackPositionTicks shouldBe 7 * TICKS_PER_MINUTE
			events shouldContainExactly listOf(DetailEvent.FocusPlayback)
		}
	}

	test("a series brings its seasons, and asks again when the server does not answer") {
		val season = detailItem(BaseItemKind.SEASON).copy(indexNumber = 1)
		page({ seasonList = listOf(season); DetailArguments(put(series).id) }) { state.seasonList shouldBe listOf(season) }
		page({ failing = "seasons"; DetailArguments(put(series).id) }) {
			state.seasonList shouldBe emptyList()
			server.failing = null
			server.seasonList = listOf(season)
			settle(2_500)
			state.seasonList shouldBe listOf(season)
		}
		// Away for longer than it asks again: coming back to the page does
		page({ failing = "seasons"; DetailArguments(put(series).id) }) {
			settle(120_000)
			server.failing = null
			server.seasonList = listOf(season)
			model.onResumed()
			settle(2_500)
			state.seasonList shouldBe listOf(season)
		}
	}

	test("without a playback in between nothing is loaded") {
		page(movie) {
			server.requests.clear()
			comeBack()
			server.requests.shouldBeEmpty()
			events.shouldBeEmpty()
		}
	}

	test("after several episodes the page shows the last one, once") {
		val later = detailItem(BaseItemKind.EPISODE, "3").copy(seriesId = series.id)
		page(episode) {
			server.put(later)
			play(last = later)
			comeBack()
			item.name shouldBe "3"
			refresh.lastPlayedItem.shouldBeNull()
		}
	}

	test("a playback stays unanswered while the server is away, and the page keeps what it has") {
		page(movie) {
			play()
			server.fail = true
			comeBack()
			item shouldBe movie

			server.fail = false
			server.put(movie.copy(userData = detailUserData(minutes = 7)))
			settle(60_000)
			comeBack()
			item.userData?.playbackPositionTicks shouldBe 7 * TICKS_PER_MINUTE
		}
	}

	val positions = mutableMapOf<Long, BaseItemDto>()
	fun at(minutes: Long) = positions.getOrPut(minutes) { movie.copy(userData = detailUserData(minutes = minutes)) }

	test("going on right after a playback starts where the server knows it ended, not where the page still is") {
		page(movie) {
			play()
			refresh.playbackEnded()
			model.onResumed()
			model.resume()
			settle()
			events.shouldBeEmpty()
			server.put(at(40))
			refresh.playbackReported()
			settle()
			events shouldContainExactly listOf(DetailEvent.Resume(at(40)))
			item shouldBe at(40)
		}
	}

	test("a page open for long asks for the position before it goes on") {
		page(at(5)) {
			server.put(at(50))
			settle(30_000)
			model.mayHaveGoneOn() shouldBe false
			settle(60_000)
			model.resume()
			settle()
			events shouldContainExactly listOf(DetailEvent.Resume(at(50)))
		}
	}

	test("a stop the server does not know yet counts from here, without the old position") {
		page(at(5)) {
			play()
			refresh.playbackEnded(movie.id, 40.minutes, now)
			model.onResumed()
			model.resume()
			settle(1_100)
			events.map { (it as DetailEvent.Resume).item.userData?.playbackPositionTicks } shouldContainExactly listOf(40 * TICKS_PER_MINUTE)

			// Told: the server decides again
			server.put(at(41))
			refresh.playbackReported(movie.id, now)
			settle(120_000)
			model.resume()
			settle()
			events.last() shouldBe DetailEvent.Resume(at(41))
		}
	}

	test("a stop that could not be told is not lost when the page loads the old position again") {
		page(at(5)) {
			play()
			refresh.playbackEnded(movie.id, 40.minutes, now)
			refresh.playbackReported()
			comeBack()
			settle(2_000)
			item.userData?.playbackPositionTicks shouldBe 40 * TICKS_PER_MINUTE
			model.resume()
			settle()
			(events.last() as DetailEvent.Resume).item.userData?.playbackPositionTicks shouldBe 40 * TICKS_PER_MINUTE

			// Marked by hand: that counts
			model.togglePlayed()
			settle()
			model.onItemChanged(movie.id)
			settle()
			item shouldBe at(5)
		}
	}

	test("the server knows the stop but does not answer in time: it still goes on from there") {
		page(at(5)) {
			play()
			refresh.playbackEnded(movie.id, 40.minutes, now)
			model.onResumed()
			refresh.playbackReported(movie.id, now)
			server.wait = CompletableDeferred()
			model.resume()
			settle(2_100)
			(events.last() as DetailEvent.Resume).item.userData?.playbackPositionTicks shouldBe 40 * TICKS_PER_MINUTE
		}
	}

	test("a series goes on where its episode was stopped, and does not wait forever for the next one") {
		val series = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.SERIES)
		val episode = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE, userData = detailUserData())
		page({ next = episode; DetailArguments(put(series).id) }) {
			play()
			refresh.playbackEnded(episode.id, 20.minutes, now)
			model.resume()
			settle(1_100)
			(events.last() as DetailEvent.Resume).item.userData?.playbackPositionTicks shouldBe 20 * TICKS_PER_MINUTE

			events.clear()
			server.wait = CompletableDeferred()
			model.resume()
			settle(2_100)
			(events.last() as DetailEvent.Resume).item.userData?.playbackPositionTicks shouldBe 20 * TICKS_PER_MINUTE
		}
	}

	/** The page of a series whose next episode is known at minute 20, [then] a playback; the server answers all but what is next. */
	fun seriesWaiting(then: Page.(BaseItemDto) -> Unit, block: Page.(BaseItemDto) -> Unit) {
		val known = episode.copy(userData = detailUserData(minutes = 20))
		page({ next = known; DetailArguments(put(series).id) }) {
			play()
			then(known)
			server.waitNext = CompletableDeferred()
			// The series itself is known anew, its next episode still on the way
			model.onItemChanged(series.id)
			settle()
			model.resume()
			block(known)
		}
	}

	test("the next episode shown from before a playback goes on where it was stopped, also once the server was told") {
		seriesWaiting({ known ->
			refresh.playbackEnded(known.id, 40.minutes, now)
			settle(1_000)
			refresh.playbackReported(known.id, now)
			settle(1_000)
		}) {
			settle(2_100)
			(events.last() as DetailEvent.Resume).item.userData?.playbackPositionTicks shouldBe 40 * TICKS_PER_MINUTE
		}
	}

	test("after another episode only the server knows which one is next") {
		val second = detailItem(BaseItemKind.EPISODE, "2").copy(seriesId = series.id)
		seriesWaiting({ refresh.playbackEnded(second.id, 20.minutes, now, episode = true) }) {
			settle(5_000)
			events.filterIsInstance<DetailEvent.Resume>().shouldBeEmpty()
			server.next = second
			server.waitNext?.complete(Unit)
			settle(2_100)
			val started = (events.last() as DetailEvent.Resume).item
			started.id shouldBe second.id
			started.userData?.playbackPositionTicks shouldBe 20 * TICKS_PER_MINUTE
		}
	}

	test("an episode watched to its end or marked is not started again while the server is slow") {
		val watched: Page.(BaseItemDto) -> Unit = { known -> refresh.playbackEnded(known.id, Duration.ZERO, now, episode = true) }
		val marked: Page.(BaseItemDto) -> Unit = { known -> refresh.userDataChanged(listOf(known.id), now) }
		for (change in listOf(watched, marked)) seriesWaiting(change) {
			settle(5_000)
			events.filterIsInstance<DetailEvent.Resume>().shouldBeEmpty()
		}
	}

	test("a film or trailer watched in between does not keep the next episode waiting") {
		seriesWaiting({ refresh.playbackEnded(movie.id, 20.minutes, now) }) { known ->
			settle(2_100)
			(events.last() as DetailEvent.Resume).item.id shouldBe known.id
		}
	}

	test("a recording goes on from the newest position too") {
		page(movie.copy(type = BaseItemKind.RECORDING)) {
			settle(120_000)
			model.mayHaveGoneOn() shouldBe true
		}
	}

	test("a page opened for the first time follows changes as well") {
		val answer = CompletableDeferred<Unit>()
		page({ wait = answer; DetailArguments(put(movie).id) }) {
			model.onResumed()
			answer.complete(Unit)
			settle()
			server.put(at(12))
			refresh.userDataChanged(listOf(movie.id), now)
			settle(2_000)
			item shouldBe at(12)
		}
	}

	test("a start does not wait long for the position") {
		page(at(5)) {
			settle(120_000)
			server.wait = CompletableDeferred()
			model.resume()
			settle(1_000)
			events.shouldBeEmpty()
			settle(1_500)
			events shouldContainExactly listOf(DetailEvent.Resume(at(5)))
		}
	}

	test("what another device changed shows on the open page and after a return, not while it is left") {
		page(movie) {
			comeBack()
			server.requests.clear()
			refresh.userDataChanged(listOf(UUID.randomUUID()), now)
			settle(2_000)
			server.requests.shouldBeEmpty()

			server.put(at(12))
			refresh.userDataChanged(listOf(movie.id), now)
			settle(2_000)
			item shouldBe at(12)
			server.requests shouldContainExactly listOf("item")

			model.onPaused()
			server.put(at(20))
			refresh.userDataChanged(listOf(movie.id), now)
			settle(5_000)
			item shouldBe at(12)
			comeBack()
			settle(1_000)
			item shouldBe at(20)
			events.shouldBeEmpty()
		}
	}

	test("an episode started on another device is the next one of the open series") {
		page(series) {
			comeBack()
			server.next = episode
			refresh.userDataChanged(listOf(series.id, episode.id), now)
			settle(2_000)
			state.nextUp shouldBe episode
		}
	}

	test("the page asks again by itself when the server does not answer after a playback") {
		page(movie) {
			play()
			server.fail = true
			comeBack()
			server.fail = false
			server.put(at(7))
			settle(3_000)
			item shouldBe at(7)
			events shouldContainExactly listOf(DetailEvent.FocusPlayback)
		}
	}

	test("a mark set while the title loads anew stays") {
		page(movie) {
			play()
			val answer = CompletableDeferred<Unit>()
			server.wait = answer
			comeBack()
			server.wait = null
			model.toggleFavorite()
			settle()
			item.userData?.isFavorite shouldBe true
			server.put(movie.copy(userData = detailUserData(favorite = true)))
			val old = server.items.getValue(movie.id)
			answer.complete(Unit)
			settle(2_000)
			item shouldBe old
			server.requests.count { it == "item" } shouldBe 2
		}
	}

	test("the page of the played episode keeps the pages below it as they are") {
		page(episode) {
			play(last = episode)
			comeBack()
			refresh.lastPlayedItem.shouldBeNull()
		}
	}

	test("the button of a started next episode asks for the focus when it comes") {
		page({
			next = episode.copy(userData = detailUserData(minutes = 3))
			DetailArguments(put(series).id)
		}) {
			events shouldContainExactly listOf(DetailEvent.OfferResume)
		}
	}

	test("what was pressed does not start the player after the page was left") {
		page(series) {
			val wait = CompletableDeferred<Unit>()
			server.next = episode
			server.wait = wait
			model.resume()
			settle()
			model.onPaused()
			wait.complete(Unit)
			settle()
			events.shouldBeEmpty()
			model.resume()
			settle()
			events shouldContainExactly listOf(DetailEvent.Resume(episode))
		}
	}

	test("the marks follow the server and tell the lists") {
		page(movie) {
			model.toggleFavorite()
			settle()
			item.userData?.isFavorite shouldBe true
			refresh.lastFavoriteUpdate shouldBe now.minusMillis(100)
			model.togglePlayed()
			settle()
			item.userData?.played shouldBe true
			refresh.lastMoviePlayback shouldBe now.minusMillis(100)
			events shouldContainExactly listOf(DetailEvent.ReloadRows)
		}
	}

	test("the watchlist is marked and unmarked, and the home screen loads its row anew") {
		page(movie) {
			model.toggleWatchlist()
			settle()
			item.userData?.likes shouldBe true
			refresh.lastFavoriteUpdate shouldBe now.minusMillis(100)
			model.toggleWatchlist()
			settle()
			item.userData?.likes shouldBe null
			server.requests.filter { it.startsWith("watchlist") } shouldContainExactly listOf("watchlist true", "watchlist false")
		}
	}

	test("a failed change keeps the mark, a second press does not send twice") {
		page(movie) {
			server.fail = true
			model.toggleFavorite()
			settle()
			item.userData?.isFavorite shouldBe false
			refresh.lastFavoriteUpdate.shouldBeNull()
			model.togglePlayed()
			settle()
			item.userData?.played shouldBe false
			events shouldContainExactly
				listOf(DetailEvent.Message(R.string.favorite_change_failed), DetailEvent.Message(R.string.played_change_failed))

			server.fail = false
			server.requests.clear()
			val wait = CompletableDeferred<Unit>()
			server.wait = wait
			model.toggleFavorite()
			settle()
			model.toggleFavorite()
			settle()
			wait.complete(Unit)
			settle()
			server.requests shouldContainExactly listOf("favorite true")
		}
	}

	test("a marked series asks for its next episode again") {
		page(series) {
			server.requests.clear()
			model.togglePlayed()
			settle()
			server.requests shouldContainExactly listOf("played true", "next", "seasons")
		}
	}

	test("a film goes on by itself, a series with the episode the server says") {
		page(movie) {
			model.resume()
			settle()
			events shouldContainExactly listOf(DetailEvent.Resume(movie))
		}
		page(series) {
			server.next = episode
			model.resume()
			settle()
			events shouldContainExactly listOf(DetailEvent.Resume(episode))
			server.next = null
			model.resume()
			settle()
			events.last() shouldBe DetailEvent.Message(R.string.msg_video_playback_error)
		}
	}

	test("the chosen version brings its own position, a refused one changes nothing") {
		val other = detailItem(BaseItemKind.MOVIE, "4K", userData = detailUserData(minutes = 9))
		val a = detailSource(movie.id.toString())
		val b = detailSource(other.id.toString())
		page(movie.copy(mediaSources = listOf(a, b))) {
			model.chooseVersion(1)
			settle()
			state.version shouldBe 0
			events shouldContainExactly listOf(DetailEvent.Message(R.string.title_load_failed))
			server.put(other.copy(mediaSources = listOf(b, a)))
			model.chooseVersion(1)
			settle()
			state.version shouldBe 1
			state.versions shouldContainExactly listOf(a, b)
			state.mediaSource shouldBe b
			item.userData?.playbackPositionTicks shouldBe 9 * TICKS_PER_MINUTE
			state.title.id shouldBe movie.id
			model.toggleFavorite()
			settle()
			item.id shouldBe other.id
			item.userData?.isFavorite shouldBe true
			state.title.userData?.isFavorite shouldBe false
			// The watchlist is about the title: the lists of the server do not know the other versions
			model.toggleWatchlist()
			settle()
			state.title.userData?.likes shouldBe true
			item.id shouldBe other.id
			item.userData?.likes shouldBe null
		}
	}

	test("a deletion leads back, a failed one stays and says so") {
		page(movie) {
			server.fail = true
			model.delete(item)
			settle()
			events shouldContainExactly listOf(DetailEvent.Message(R.string.item_deletion_failed, "MOVIE"))
			refresh.lastDeletedItemId.shouldBeNull()
			server.fail = false
			model.delete(item)
			settle()
			events.last() shouldBe DetailEvent.Leave
			refresh.lastDeletedItemId shouldBe movie.id
		}
	}

	test("the episode the user agreed to is deleted, not the one the page went on to") {
		page(episode) {
			val asked = item
			val last = server.put(detailItem(BaseItemKind.EPISODE, "3"))
			play(last)
			comeBack()
			item.id shouldBe last.id
			events.clear()

			model.delete(asked)
			settle()
			server.deleted shouldContainExactly listOf(episode.id)
			refresh.lastDeletedItemId shouldBe episode.id
			// The page shows another one, which is still there
			events shouldNotContain DetailEvent.Leave
		}
	}

	test("a broadcast is recorded once, and a series is ended as a series") {
		val program = detailItem(BaseItemKind.PROGRAM).copy(isSeries = true)
		page({ DetailArguments(put(program).id, channelId = UUID.randomUUID(), program = program) }) {
			server.requests.clear()
			server.put(program.copy(timerId = "t"))
			model.toggleRecording()
			settle()
			server.requests shouldContainExactly listOf("record", "program")
			state.program?.timerId shouldBe "t"
			events.last() shouldBe DetailEvent.Message(R.string.msg_set_to_record)

			server.put(program.copy(timerId = "t", seriesTimerId = "s"))
			model.recordSeries()
			settle()
			state.program?.seriesTimerId shouldBe "s"

			server.requests.clear()
			server.put(program)
			model.recordSeries()
			settle()
			model.cancelSeriesRecording("s")
			settle()
			server.requests shouldContainExactly listOf("cancelSeries s", "program")
			state.program?.timerId.shouldBeNull()
			refresh.lastDeletedItemId shouldBe program.id
			events.last() shouldBe DetailEvent.Message(R.string.msg_recording_cancelled)
		}
	}

	test("the button of a recording waits until the server says what is planned") {
		val program = detailItem(BaseItemKind.PROGRAM)
		page({ DetailArguments(put(program).id, channelId = UUID.randomUUID(), program = program) }) {
			server.put(program.copy(timerId = "t"))
			server.failing = "program"
			model.toggleRecording()
			settle()
			events shouldContainExactly listOf(DetailEvent.Message(R.string.msg_set_to_record))
			server.requests.clear()
			model.toggleRecording()
			settle()
			server.requests.shouldBeEmpty()
			server.failing = null
			settle(2_000)
			state.program?.timerId shouldBe "t"
		}
	}

	test("a recording the server refuses is not shown as planned") {
		val program = detailItem(BaseItemKind.PROGRAM)
		page({ DetailArguments(put(program).id, channelId = UUID.randomUUID(), program = program) }) {
			server.fail = true
			model.toggleRecording()
			settle()
			state.program?.timerId.shouldBeNull()
			events shouldContainExactly listOf(DetailEvent.Message(R.string.recording_change_failed))
		}
	}

	test("a series recording shows its days and takes over new options") {
		fun planned() = TimerInfoDto(
			id = UUID.randomUUID().toString(),
			name = "Folge",
			startDate = LocalDateTime.of(2026, 12, 24, 20, 0),
			channelId = UUID.randomUUID(),
		)
		page({
			planned = listOf(planned())
			DetailArguments(null, seriesTimer = timer)
		}) {
			item.name shouldBe "Serie"
			item.overview shouldBe "Text null"
			model.schedule.value.size shouldBe 1

			server.planned = emptyList()
			model.saveSeriesTimer(server.timer.copy(prePaddingSeconds = 60))
			settle()
			item.overview shouldBe "Text 60"
			model.schedule.value.size shouldBe 1
			settle(SCHEDULE_DELAY_MS)
			model.schedule.value.shouldBeEmpty()
		}
	}

	test("the end of a series recording leads back") {
		page({ DetailArguments(null, seriesTimer = timer) }) {
			model.cancelSeries()
			settle()
			server.requests shouldContain "cancelSeries ${server.timer.id}"
			events shouldContainExactly listOf(DetailEvent.Message(R.string.msg_recording_cancelled), DetailEvent.Leave)
		}
	}

	test("a series recording without a usable id leads back") {
		page({ DetailArguments(null, seriesTimer = timer.copy(id = "x")) }) { events shouldContainExactly listOf(DetailEvent.Leave) }
	}

	test("a card's menu changed this title: it is loaded again, another one is not") {
		page(movie) {
			server.requests.clear()
			model.onItemChanged(UUID.randomUUID())
			settle()
			server.requests.shouldBeEmpty()
			server.put(movie.copy(userData = detailUserData(played = true)))
			model.onItemChanged(movie.id)
			settle()
			item.userData?.played shouldBe true
			events shouldNotContain DetailEvent.FocusPlayback
		}
	}

	test("on the page of a series the menu of any card may have changed what comes next") {
		page(series) {
			server.requests.clear()
			model.onItemChanged(UUID.randomUUID())
			settle()
			server.requests shouldContainExactly listOf("item", "next", "seasons")
		}
	}
})
