package org.jellyfin.androidtv.ui.player

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.preference.constant.PlayerControlsStyle
import org.jellyfin.androidtv.ui.player.video.PlayerAbilities
import org.jellyfin.androidtv.ui.player.video.PlayerButton
import org.jellyfin.androidtv.ui.player.video.PlayerControlOptions
import org.jellyfin.androidtv.ui.player.video.PlayerDisplayMode
import org.jellyfin.androidtv.ui.player.video.PlayerTransport
import org.jellyfin.androidtv.ui.player.video.TrickplayTile
import org.jellyfin.androidtv.ui.player.video.bestDisplayMode
import org.jellyfin.androidtv.ui.player.video.chapterAt
import org.jellyfin.androidtv.ui.player.video.endTime
import org.jellyfin.androidtv.ui.player.video.formatOffset
import org.jellyfin.androidtv.ui.player.video.formatPosition
import org.jellyfin.androidtv.ui.player.video.formatRemaining
import org.jellyfin.androidtv.ui.player.video.playerBarItems
import org.jellyfin.androidtv.ui.player.video.playerMenuItems
import org.jellyfin.androidtv.ui.player.video.skipOfferTime
import org.jellyfin.androidtv.ui.player.video.trickplaySample
import org.jellyfin.androidtv.ui.player.video.trickplayStrip
import org.jellyfin.androidtv.ui.player.video.trickplayTile
import org.jellyfin.androidtv.ui.player.video.trickplayWidth
import java.time.LocalDateTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class PlayerPartsTests : FunSpec({
	val uhd60 = PlayerDisplayMode(1, 3840, 2160, 60f)
	val uhd24 = PlayerDisplayMode(2, 3840, 2160, 24f)
	val uhd23 = PlayerDisplayMode(3, 3840, 2160, 23.976f)
	val hd50 = PlayerDisplayMode(4, 1920, 1080, 50f)
	val hd23 = PlayerDisplayMode(5, 1920, 1080, 23.976f)
	val sd50 = PlayerDisplayMode(6, 720, 576, 50f)
	val modes = listOf(uhd60, uhd24, uhd23, hd50, hd23, sd50)
	fun best(width: Int, height: Int, rate: Float, keepSize: Boolean = false, from: List<PlayerDisplayMode> = modes) =
		bestDisplayMode(from, uhd60, width, height, rate, keepSize)

	test("the TV goes to the frame rate of the video, 23.976 is not 24") {
		best(3840, 2160, 23.976f) shouldBe uhd23
		best(3840, 2160, 24f) shouldBe uhd24
	}

	test("the size closest to the video wins, or the one of the panel") {
		best(1920, 1080, 23.976f) shouldBe hd23
		best(1920, 1080, 23.976f, keepSize = true) shouldBe uhd23
	}

	test("a multiple of the frame rate does, but never a smaller or an SD picture") {
		best(1280, 720, 25f) shouldBe hd50
		best(720, 576, 50f) shouldBe hd50
		best(3840, 2160, 50f) shouldBe null
		best(1920, 1080, 24f, from = listOf(uhd60)) shouldBe uhd60
	}

	test("an unknown frame rate switches nothing") {
		best(1920, 1080, 0f) shouldBe null
		best(1920, 1080, Float.NaN) shouldBe null
	}

	test("the tile of a position is found on its sheet") {
		fun tile(position: Duration, count: Int = 0) = trickplayTile(position, interval = 10_000, columns = 10, rows = 10, width = 320, height = 180, count = count)
		tile(Duration.ZERO) shouldBe TrickplayTile(0, 0, 0)
		tile(119.seconds) shouldBe TrickplayTile(0, 320, 180)
		tile(1000.seconds) shouldBe TrickplayTile(1, 0, 0)
		// Beyond the last one the server made
		tile(2.hours, count = 5) shouldBe TrickplayTile(0, 4 * 320, 0)
		trickplayTile(1.seconds, interval = 0, columns = 1, rows = 1, width = 1, height = 1, count = 0) shouldBe null
	}

	test("trickplay pictures are decoded no larger than the preview needs, and never too much at once") {
		trickplaySample(720, 404, 360, 202) shouldBe 2
		trickplaySample(720, 404, 480, 270) shouldBe 1
		trickplaySample(320, 180, 480, 270) shouldBe 1
		// Cinemascope: the width would do, the height not
		trickplaySample(720, 300, 360, 202) shouldBe 1
		trickplaySample(1920, 1080, 480, 270) shouldBe 4

		// The sheets of 320 px stay one piece
		trickplayStrip(row = 7, rows = 10, sheetWidth = 3200, height = 180, sample = 1) shouldBe 0..9
		// 7200 x 4040 px are 116 MB, more than Android draws
		for (width in listOf(320, 480, 720, 1280, 1920)) for (sample in listOf(1, 2, 4)) for (row in 0..9) {
			val strip = trickplayStrip(row, rows = 10, sheetWidth = width * 10, height = width * 9 / 16, sample = sample)
			(row in strip) shouldBe true
			(strip.last <= 9) shouldBe true
			val bytes = (width * 10 / sample).toLong() * (width * 9 / 16 / sample) * 4 * strip.count()
			(bytes <= 32 * 1024 * 1024 || strip.count() == 1) shouldBe true
		}
		// Every row belongs to one strip only, or going on would decode again and again
		(0..9).map { trickplayStrip(it, rows = 10, sheetWidth = 7200, height = 404, sample = 1) }.distinct() shouldBe
			listOf(0..1, 2..3, 4..5, 6..7, 8..9)
	}

	test("of several trickplay sizes the smallest that is sharp enough is taken") {
		trickplayWidth(listOf(320, 720, 1280), 480) shouldBe 720
		trickplayWidth(listOf(320, 450), 480) shouldBe 450
		trickplayWidth(emptyList(), 480) shouldBe null
	}

	test("times are written the same everywhere") {
		formatPosition(72.minutes + 4.seconds) shouldBe "1:12:04"
		formatPosition(124.seconds) shouldBe "2:04"
		formatRemaining(10.minutes, 90.minutes) shouldBe "\u22121:20:00"
		// Past a length that was reported too short
		formatRemaining(11.minutes, 10.minutes) shouldBe "\u22120:00"
		formatOffset((-10).seconds) shouldBe "\u22120:10"
		formatOffset(90.seconds) shouldBe "+1:30"
	}

	test("the end counts the speed") {
		val now = LocalDateTime.of(2026, 1, 1, 20, 0)
		endTime(now, 30.minutes, 90.minutes, 1f) shouldBe now.plusMinutes(60)
		endTime(now, 30.minutes, 90.minutes, 2f) shouldBe now.plusMinutes(30)
	}

	test("the chapter of a position") {
		val starts = listOf(Duration.ZERO, 5.minutes, 10.minutes)
		chapterAt(starts, 5.minutes) shouldBe 1
		chapterAt(starts, 1.hours) shouldBe 2
		chapterAt(listOf(1.minutes), 5.seconds) shouldBe -1
	}

	test("a skip is offered for eight seconds, not at the end of its part") {
		skipOfferTime(1.minutes, 2.minutes) shouldBe 8.seconds
		skipOfferTime(1.minutes, 1.minutes + 4.seconds) shouldBe 3.seconds
		skipOfferTime(1.minutes, 1.minutes + 500.milliseconds) shouldBe Duration.ZERO
	}

	test("the bar has what the video can do") {
		val film = playerBarItems(PlayerControlOptions(), PlayerAbilities(subtitles = true))
		film.transport shouldContainExactly listOf(PlayerTransport.REWIND, PlayerTransport.PLAY, PlayerTransport.FORWARD)
		film.options shouldContainExactly listOf(PlayerButton.SUBTITLES, PlayerButton.SLEEP_TIMER, PlayerTransport.MORE)

		val live = playerBarItems(PlayerControlOptions(), PlayerAbilities(live = true, record = true))
		live.transport shouldContainExactly listOf(PlayerTransport.PLAY, PlayerTransport.CHANNELS, PlayerTransport.GUIDE, PlayerTransport.RECORD)
	}

	test("no more button when nothing is behind it") {
		val all = PlayerControlOptions(barButtons = PlayerButton.entries, menuButtons = emptyList())
		playerBarItems(all, PlayerAbilities()).options shouldNotContain PlayerTransport.MORE
	}

	test("the drawer has everything, live TV neither speed nor quality") {
		val drawer = PlayerControlOptions(style = PlayerControlsStyle.DRAWER)
		playerBarItems(drawer, PlayerAbilities()).options shouldContainExactly listOf(PlayerTransport.SETTINGS)
		playerMenuItems(drawer, PlayerAbilities(subtitles = true)) shouldContain PlayerButton.SUBTITLES
		playerMenuItems(drawer, PlayerAbilities(live = true)) shouldNotContain PlayerButton.SPEED
		playerMenuItems(PlayerControlOptions(), PlayerAbilities(subtitles = true)) shouldNotContain PlayerButton.SUBTITLES
	}
})
