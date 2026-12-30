package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.tv.details.DetailAction
import org.jellyfin.androidtv.ui.tv.details.DetailActions
import org.jellyfin.androidtv.ui.tv.details.DetailButtons
import org.jellyfin.androidtv.ui.tv.details.DetailRights
import org.jellyfin.androidtv.ui.tv.details.DetailState
import org.jellyfin.androidtv.ui.tv.details.ResumeLabel
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import java.time.LocalDateTime
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import org.jellyfin.androidtv.data.repository.ExternalPlayer
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.extensions.inWholeTicks

private val now = LocalDateTime.of(2026, 12, 23, 20, 0)
private val nobody = DetailRights(manageRecordings = false, trailer = false)
private val manager = nobody.copy(manageRecordings = true)

private fun buttons(state: DetailState, rights: DetailRights = nobody) = DetailActions.buttons(state, rights, now)
private fun all(state: DetailState, rights: DetailRights = nobody) = DetailActions.all(state, rights, now).map { it.action }
private val DetailButtons.actions get() = shown.map { it.action }
private val DetailButtons.menuActions get() = menu.map { it.action }
private fun DetailButtons.button(action: DetailAction) = shown.first { it.action == action }

class DetailActionsTests : FunSpec({
	val movie = detailItem(BaseItemKind.MOVIE)
	val series = detailItem(BaseItemKind.SERIES).copy(isFolder = true, childCount = 2)
	val episode = detailItem(BaseItemKind.EPISODE).copy(seriesId = UUID.randomUUID())
	val program = detailItem(BaseItemKind.PROGRAM, userData = null).copy(endDate = now.plusHours(1))

	test("a film that was not started") {
		buttons(DetailState(movie)).actions shouldContainExactly
			listOf(DetailAction.PLAY, DetailAction.WATCHLIST, DetailAction.WATCHED, DetailAction.FAVORITE, DetailAction.PLAYLIST)
	}

	test("the watchlist says whether the film is on it, a seen film is not offered") {
		fun button(state: DetailState) = DetailActions.all(state, nobody, now).firstOrNull { it.action == DetailAction.WATCHLIST }
		button(DetailState(movie))?.text shouldBe R.string.watchlist_mark
		val marked = button(DetailState(movie.copy(userData = detailUserData().copy(likes = true))))
		marked?.active shouldBe true
		marked?.text shouldBe R.string.watchlist_marked
		button(DetailState(movie.copy(userData = detailUserData(played = true)))) shouldBe null
		button(DetailState(episode)) shouldBe null
	}

	test("a started film goes on where it was, a little earlier if the settings say so") {
		val started = DetailState(movie.copy(userData = detailUserData(minutes = 4)))
		val button = buttons(started, nobody.copy(preroll = 10.seconds)).shown.first()
		button.action shouldBe DetailAction.RESUME
		button.resume shouldBe ResumeLabel.Position(4.minutes - 10.seconds)
	}

	test("the way back never leads before the start") {
		val started = DetailState(movie.copy(userData = detailUserData(minutes = 1)))
		buttons(started, nobody.copy(preroll = 90.seconds)).shown.first().resume shouldBe ResumeLabel.Position(0.seconds)
	}

	test("with the wide button only four fit, the watchlist and the favorite move into the menu first") {
		val state = DetailState(movie.copy(userData = detailUserData(minutes = 4), canDelete = true))
		val buttons = buttons(state)
		buttons.actions shouldContainExactly listOf(
			DetailAction.RESUME, DetailAction.PLAY, DetailAction.WATCHED, DetailAction.DELETE, DetailAction.MORE,
		)
		buttons.menuActions shouldContainExactly listOf(DetailAction.WATCHLIST, DetailAction.FAVORITE, DetailAction.PLAYLIST)
	}

	test("a film with versions that can be deleted keeps to five buttons as well") {
		val versions = listOf(detailSource("a"), detailSource("b"))
		val buttons = buttons(DetailState(movie.copy(canDelete = true, mediaSources = versions)))
		buttons.actions.size shouldBe 5
		buttons.menuActions shouldContainExactly listOf(DetailAction.WATCHLIST, DetailAction.FAVORITE, DetailAction.PLAYLIST)
	}

	test("without it five fit and nothing is hidden") {
		val state = DetailState(series.copy(userData = detailUserData(played = true)))
		buttons(state).actions shouldContainExactly listOf(
			DetailAction.PLAY, DetailAction.SHUFFLE, DetailAction.WATCHED, DetailAction.FAVORITE, DetailAction.PLAYLIST,
		)
		buttons(state).menu.shouldBeEmpty()
	}

	test("each installed player is offered in the menu for a single video, not for a series or a broadcast") {
		val rights = nobody.copy(players = listOf(ExternalPlayer("VLC", "a/b"), ExternalPlayer("mpv", "c/d")))
		val film = buttons(DetailState(movie), rights)
		film.actions shouldContainExactly
			listOf(DetailAction.PLAY, DetailAction.WATCHLIST, DetailAction.WATCHED, DetailAction.FAVORITE, DetailAction.MORE)
		film.menu.mapNotNull { it.player?.name } shouldContainExactly listOf("VLC", "mpv")
		// Five buttons and the one of the menu are too many
		val full = buttons(DetailState(movie.copy(canDelete = true)), rights)
		full.actions.size shouldBe 5
		full.menuActions shouldContainExactly listOf(DetailAction.PLAY_WITH, DetailAction.PLAY_WITH, DetailAction.FAVORITE, DetailAction.PLAYLIST)
		buttons(DetailState(series), rights).menuActions.contains(DetailAction.PLAY_WITH) shouldBe false
		buttons(DetailState(program, program), rights).menuActions.contains(DetailAction.PLAY_WITH) shouldBe false
	}

	test("the tracks can be chosen for a video this app plays, if there is a choice") {
		val audio = detailStream(MediaStreamType.AUDIO, 1)
		val film = DetailState(movie.copy(mediaSources = listOf(detailSource("a", audio, detailStream(MediaStreamType.SUBTITLE, 2)))))
		buttons(film).actions.contains(DetailAction.TRACKS) shouldBe true
		buttons(film, nobody.copy(playsExternal = true)).run { actions + menuActions }.contains(DetailAction.TRACKS) shouldBe false
		buttons(DetailState(movie.copy(mediaSources = listOf(detailSource("a", audio))))).actions.contains(DetailAction.TRACKS) shouldBe false
	}

	test("the menu keeps its own order and says what the favorite does") {
		val state = DetailState(series.copy(canDelete = true, userData = detailUserData(favorite = true, percentage = 10.0)))
		val buttons = buttons(state, nobody.copy(trailer = true))
		buttons.menuActions shouldContainExactly
			listOf(DetailAction.SHUFFLE, DetailAction.TRAILER, DetailAction.WATCHLIST, DetailAction.FAVORITE, DetailAction.PLAYLIST)
		buttons.menu.first { it.action == DetailAction.FAVORITE }.text shouldBe R.string.lbl_remove_favorite
	}

	test("a series goes on only when it was started and is not finished") {
		fun resumes(state: DetailState) = DetailAction.RESUME in all(state)
		resumes(DetailState(series)) shouldBe false
		resumes(DetailState(series.copy(userData = detailUserData(percentage = 10.0)))) shouldBe true
		resumes(DetailState(series.copy(userData = detailUserData(percentage = 100.0, played = true)))) shouldBe false
		// Only the first episode was started: nothing counts as watched yet
		resumes(DetailState(series, nextUp = episode.copy(userData = detailUserData(minutes = 3)))) shouldBe true
		resumes(DetailState(series, nextUp = episode)) shouldBe false

		val started = DetailState(series.copy(userData = detailUserData().copy(playedPercentage = 90.0)))
		resumes(started) shouldBe true
		resumes(started.copy(nextUpKnown = true)) shouldBe false
		resumes(started.copy(nextUpKnown = true, nextUp = episode)) shouldBe true
	}

	test("the button of a series names the episode once it is known") {
		val started = DetailState(series.copy(userData = detailUserData(percentage = 10.0)))
		buttons(started).shown.first().resume shouldBe ResumeLabel.NextUp
		buttons(started.copy(nextUp = episode.copy(parentIndexNumber = 1, indexNumber = 2)))
			.shown.first().resume shouldBe ResumeLabel.Episode(1, 2)
		// One that was started says how much is left
		val begun = episode.copy(parentIndexNumber = 1, indexNumber = 2, runTimeTicks = 30.minutes.inWholeTicks, userData = detailUserData(minutes = 7))
		buttons(started.copy(nextUp = begun)).shown.first().resume shouldBe ResumeLabel.Episode(1, 2, minutesLeft = 23)
	}

	test("the episode before shows once it is known") {
		all(DetailState(episode)) shouldNotContain DetailAction.PREVIOUS_EPISODE
		all(DetailState(episode, previous = UUID.randomUUID())) shouldContain DetailAction.PREVIOUS_EPISODE
	}

	test("missing episodes and people have nothing to play") {
		all(DetailState(episode.copy(locationType = LocationType.VIRTUAL))) shouldNotContain DetailAction.PLAY
		all(DetailState(detailItem(BaseItemKind.PERSON))) shouldContainExactly listOf(DetailAction.FAVORITE)
	}

	test("an artist can be queued, shuffled and mixed, but not marked as watched") {
		val artist = detailItem(BaseItemKind.MUSIC_ARTIST).copy(isFolder = true, childCount = 3)
		all(DetailState(artist)) shouldContainExactly listOf(
			DetailAction.PLAY, DetailAction.QUEUE, DetailAction.SHUFFLE, DetailAction.INSTANT_MIX, DetailAction.FAVORITE,
		)
	}

	test("versions are offered from two on") {
		val one = movie.copy(mediaSources = listOf(detailSource("a")))
		all(DetailState(one)) shouldNotContain DetailAction.VERSIONS
		all(DetailState(one.copy(mediaSources = listOf(detailSource("a"), detailSource("b"))))) shouldContain DetailAction.VERSIONS
	}

	test("a broadcast is recorded only by those who may, and only until it is over") {
		val state = DetailState(program, program)
		all(state) shouldContainExactly listOf(DetailAction.PLAY)
		all(state, manager) shouldContainExactly listOf(DetailAction.PLAY, DetailAction.RECORD)
		val over = program.copy(endDate = now.minusMinutes(1))
		all(DetailState(over, over), manager) shouldNotContain DetailAction.RECORD
		// The guide does not always know when it ends
		val open = program.copy(endDate = null)
		all(DetailState(open, open), manager) shouldNotContain DetailAction.RECORD
	}

	test("the series buttons light up and open the options once the series is recorded") {
		val show = program.copy(isSeries = true)
		all(DetailState(show, show), manager) shouldNotContain DetailAction.SERIES_SETTINGS
		val recorded = show.copy(timerId = "t", seriesTimerId = "s")
		val buttons = buttons(DetailState(show, recorded), manager)
		buttons.button(DetailAction.RECORD).active shouldBe true
		buttons.button(DetailAction.RECORD_SERIES).active shouldBe true
		buttons.actions shouldContain DetailAction.SERIES_SETTINGS
	}

	test("the page of a series recording only changes the recording") {
		val folder = detailItem(BaseItemKind.FOLDER, userData = null)
		all(DetailState(folder, seriesTimer = SeriesTimerInfoDto(id = "s")), manager.copy(trailer = false)) shouldContainExactly
			listOf(DetailAction.SERIES_SETTINGS, DetailAction.CANCEL_SERIES)
	}

	test("recordings are deleted only by those who manage them") {
		val recording = detailItem(BaseItemKind.RECORDING).copy(canDelete = true)
		all(DetailState(recording)) shouldNotContain DetailAction.DELETE
		all(DetailState(recording), manager) shouldContain DetailAction.DELETE
	}

	test("a title without user data has neither mark and does not crash") {
		val bare: BaseItemDto = series.copy(userData = null)
		all(DetailState(bare)) shouldContainExactly listOf(DetailAction.PLAY, DetailAction.SHUFFLE, DetailAction.PLAYLIST)
	}
})
