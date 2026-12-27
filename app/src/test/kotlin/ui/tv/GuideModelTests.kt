package org.jellyfin.androidtv.ui.tv.guide

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.ui.livetv.ChannelSorting
import org.jellyfin.androidtv.ui.livetv.GuideFilters
import org.jellyfin.androidtv.ui.livetv.tvChannel
import org.jellyfin.androidtv.ui.livetv.tvProgram
import org.jellyfin.sdk.model.api.BaseItemDto
import java.time.LocalDateTime
import java.time.ZoneId

internal val GUIDE_START: LocalDateTime = LocalDateTime.of(2026, 5, 4, 20, 10)

internal fun guideOptions(filters: GuideFilters = noFilters(), badges: Set<GuideBadge> = GuideBadge.entries.toSet(), favoritesFirst: Boolean = false) =
	GuideOptions(ChannelSorting(byLastPlayed = false, favoritesFirst = favoritesFirst), colors = true, badges = badges, filters = filters)

internal fun noFilters() = mockk<GuideFilters> { every { this@mockk.any() } returns false }

class GuideModelTests : FunSpec({
	val window = GuideWindow(GUIDE_START, 2)
	val channel = tvChannel()
	fun GuideCell.time() = start to end

	test("the timeline names the start and every half hour") {
		window.marks() shouldContainExactly listOf(0, 20, 50, 80, 110)
		GuideWindow(GUIDE_START.withMinute(0), 1).marks() shouldContainExactly listOf(0, 30)
		// The start would stand on top of the first half hour
		GuideWindow(GUIDE_START.withMinute(25), 1).marks() shouldContainExactly listOf(5, 35)
	}

	test("a channel without programs gets empty half hours") {
		val cells = guideCells(emptyList(), window, guideOptions())
		cells.map { it.time() } shouldContainExactly listOf(0 to 30, 30 to 60, 60 to 90, 90 to 120)
		cells.all { it.program == null } shouldBe true
	}

	test("the cells fill the window without a gap") {
		val before = tvProgram(channel, GUIDE_START.minusMinutes(40), 60)
		val overlapping = tvProgram(channel, GUIDE_START.plusMinutes(10), 30)
		val later = tvProgram(channel, GUIDE_START.plusMinutes(50), 30)
		val cells = guideCells(listOf(before, overlapping, later), window, guideOptions())

		cells.map { it.time() } shouldContainExactly listOf(0 to 20, 20 to 50, 50 to 80, 80 to 120)
		cells.map { it.program } shouldContainExactly listOf(before, null, later, null)
		cells.map { it.startsEarlier } shouldContainExactly listOf(true, false, false, false)
	}

	test("a program over the end stops at the window") {
		guideCells(listOf(tvProgram(channel, GUIDE_START.plusMinutes(100), 90)), window, guideOptions()).last().time() shouldBe (100 to 120)
	}

	test("the night the clocks go forward has no hour without programs") {
		// 02:00 to 03:00 is left out
		val night = GuideWindow(LocalDateTime.of(2027, 3, 28, 1, 0), 3, ZoneId.of("Europe/Vienna"))
		val first = tvProgram(channel, LocalDateTime.of(2027, 3, 28, 1, 0), 60).copy(endDate = LocalDateTime.of(2027, 3, 28, 3, 0))
		val second = tvProgram(channel, LocalDateTime.of(2027, 3, 28, 3, 0), 60)
		guideCells(listOf(first, second), night, guideOptions()).map { it.time() } shouldContainExactly listOf(0 to 60, 60 to 120, 120 to 180)
		night.timeAt(60) shouldBe LocalDateTime.of(2027, 3, 28, 3, 0)
		night.end shouldBe LocalDateTime.of(2027, 3, 28, 5, 0)
	}

	test("the hour that comes twice when the clocks go back shows the programs of both") {
		val night = GuideWindow(LocalDateTime.of(2026, 10, 25, 2, 0), 3, ZoneId.of("Europe/Vienna"))
		fun at(hour: Int, minute: Int) = LocalDateTime.of(2026, 10, 25, hour, minute)
		val programs = listOf(at(2, 0) to at(2, 40), at(2, 40) to at(2, 10), at(2, 10) to at(3, 0), at(3, 0) to at(4, 0))
			.map { (start, end) -> tvProgram(channel, start, 0).copy(endDate = end) }
		guideCells(programs, night, guideOptions()).map { it.time() } shouldContainExactly listOf(0 to 40, 40 to 70, 70 to 120, 120 to 180)
	}

	test("the cell at a minute, and the last one at the end") {
		val row = GuideRow(channel, guideCells(emptyList(), window, guideOptions()))
		row.indexAt(0) shouldBe 0
		row.indexAt(29) shouldBe 0
		row.indexAt(30) shouldBe 1
		row.indexAt(120) shouldBe 3
		GuideRow(channel, null).indexAt(0) shouldBe -1
	}

	test("badges follow the settings; a premiere is not called new as well") {
		val program = tvProgram(channel, GUIDE_START, 30).copy(isPremiere = true, isLive = true, isHd = true, officialRating = "FSK-12")
		fun badges(shown: Set<GuideBadge>) = guideCells(listOf(program), window, guideOptions(badges = shown)).first().badges

		badges(GuideBadge.entries.toSet()) shouldContainExactly listOf(GuideBadge.PREMIERE, GuideBadge.LIVE, GuideBadge.RATING, GuideBadge.HD)
		badges(setOf(GuideBadge.RATING)) shouldContainExactly listOf(GuideBadge.RATING)
	}

	test("the recording of a cell") {
		val program = tvProgram(channel, GUIDE_START, 30)
		GuideCell(program, 0, 30).recording shouldBe null
		GuideCell(program.copy(timerId = "a"), 0, 30).recording shouldBe GuideRecording.PROGRAM
		GuideCell(program.copy(seriesTimerId = "b"), 0, 30).recording shouldBe GuideRecording.SERIES
		GuideCell(program.copy(timerId = "a", seriesTimerId = "b"), 0, 30).recording shouldBe GuideRecording.BOTH
	}

	test("what the window of a program offers") {
		val program = tvProgram(channel, GUIDE_START, 30).copy(isSeries = true)
		val end = GUIDE_START.plusMinutes(30)
		fun actions(minute: Long, canRecord: Boolean = true, program: BaseItemDto? = null) =
			programActions(program, GUIDE_START, end, GUIDE_START.plusMinutes(minute), canRecord)

		actions(-10, program = program) shouldContainExactly
			listOf(ProgramAction.RECORD, ProgramAction.RECORD_SERIES, ProgramAction.TUNE, ProgramAction.FAVORITE)
		actions(10, program = program) shouldContainExactly
			listOf(ProgramAction.TUNE, ProgramAction.RECORD, ProgramAction.RECORD_SERIES, ProgramAction.FAVORITE)
		actions(-10, program = program.copy(timerId = "a", seriesTimerId = "b")) shouldContainExactly
			listOf(ProgramAction.CANCEL_RECORDING, ProgramAction.CANCEL_SERIES, ProgramAction.SERIES_SETTINGS, ProgramAction.TUNE, ProgramAction.FAVORITE)
		actions(-10, canRecord = false, program = program) shouldContainExactly listOf(ProgramAction.TUNE, ProgramAction.FAVORITE)
		actions(-10) shouldContainExactly listOf(ProgramAction.TUNE, ProgramAction.FAVORITE)
		actions(30, program = program) shouldContainExactly listOf(ProgramAction.TUNE)
	}

	context("where the guide stands") {
		fun target(position: Float, start: Int, end: Int, minute: Int, sideways: Boolean) =
			guideScrollTarget(position, visible = 100f, GuideCell(null, start, end), minute, sideways, minutes = 540)

		test("a move to the right shows the program, a long one from its start") {
			target(0f, 30, 60, 30, sideways = true) shouldBe 0f
			target(0f, 90, 150, 90, sideways = true) shouldBe 50f
			target(0f, 90, 290, 90, sideways = true) shouldBe 90f
		}
		test("a move to the left shows the start") {
			target(60f, 30, 90, 30, sideways = true) shouldBe 30f
		}
		test("up and down does not move the guide while the time is in sight") {
			target(60f, 10, 300, 80, sideways = false) shouldBe 60f
			target(60f, 200, 230, 200, sideways = false) shouldBe 130f
		}
		test("it never leaves the window") {
			target(0f, 500, 540, 500, sideways = true) shouldBe 440f
			guideScrollTarget(0f, 1000f, GuideCell(null, 500, 540), 500, sideways = true, minutes = 540) shouldBe 0f
			guideScrollTarget(70f, 100f, null, 0, sideways = true, minutes = 540) shouldBe 70f
		}
	}

	test("the list keeps a row to spare around the selected one") {
		guideRowTarget(position = 0f, visible = 500, row = 2, rows = 50, rowHeight = 100) shouldBe 0f
		guideRowTarget(position = 0f, visible = 500, row = 4, rows = 50, rowHeight = 100) shouldBe 100f
		guideRowTarget(position = 1000f, visible = 500, row = 9, rows = 50, rowHeight = 100) shouldBe 800f
		guideRowTarget(position = 1000f, visible = 500, row = 0, rows = 50, rowHeight = 100) shouldBe 0f
		guideRowTarget(position = 4000f, visible = 500, row = 49, rows = 50, rowHeight = 100) shouldBe 4500f
		guideRowTarget(position = 0f, visible = 500, row = 2, rows = 3, rowHeight = 100) shouldBe 0f
	}
})
