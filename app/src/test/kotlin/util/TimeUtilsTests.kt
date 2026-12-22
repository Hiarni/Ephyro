package org.jellyfin.androidtv.util

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.jellyfin.androidtv.R
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** English plurals: the platform picks "one" for 1 and "other" for the rest. */
private fun pluralContext(): Context {
	val resources = mockk<Resources> {
		every { getQuantityString(any(), any(), *anyVararg()) } answers {
			val unit = when (firstArg<Int>()) {
				R.plurals.seconds -> "second"
				R.plurals.minutes -> "minute"
				R.plurals.hours -> "hour"
				else -> error("unexpected plural")
			}
			val quantity = secondArg<Int>()
			if (quantity == 1) "$quantity $unit" else "$quantity ${unit}s"
		}
	}
	return mockk { every { this@mockk.resources } returns resources }
}

/** English texts for the friendly dates, weekday and date in US format. */
@Suppress("DEPRECATION")
private fun dateContext(): Context {
	val configuration = mockk<Configuration>()
	configuration.locale = Locale.US
	val resources = mockk<Resources> { every { this@mockk.configuration } returns configuration }
	return mockk {
		every { this@mockk.resources } returns resources
		every { getString(R.string.lbl_today) } returns "Today"
		every { getString(R.string.lbl_tomorrow) } returns "Tomorrow"
		for (days in listOf(7, 9, 366)) every { getString(R.string.lbl_in_x_days, days) } returns "In $days days"
	}
}

private fun weekday(date: LocalDateTime) = DateTimeFormatter.ofPattern("EE", Locale.US).format(date)
private fun fullDate(date: LocalDateTime) =
	DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT).withLocale(Locale.US).format(date)

class TimeUtilsTests : FunSpec({
	test("TimeUtils.secondsToMillis() works correctly") {
		TimeUtils.secondsToMillis(0.0) shouldBe 0
		TimeUtils.secondsToMillis(1.0) shouldBe 1000
		TimeUtils.secondsToMillis(1.25) shouldBe 1250
		TimeUtils.secondsToMillis(0.0004) shouldBe 0
		TimeUtils.secondsToMillis(0.0005) shouldBe 1
		TimeUtils.secondsToMillis(Double.NaN) shouldBe 0
	}

	test("TimeUtils.formatMillis() works correctly") {
		TimeUtils.formatMillis(0) shouldBe "0:00"
		TimeUtils.formatMillis(13000) shouldBe "0:13"
		TimeUtils.formatMillis(300000) shouldBe "5:00"
		TimeUtils.formatMillis(541000) shouldBe "9:01"
		TimeUtils.formatMillis(599000) shouldBe "9:59"
		TimeUtils.formatMillis(1560000) shouldBe "26:00"
		TimeUtils.formatMillis(1561000) shouldBe "26:01"
		TimeUtils.formatMillis(1603000) shouldBe "26:43"
		TimeUtils.formatMillis(3600000) shouldBe "1:00:00"
		TimeUtils.formatMillis(3661000) shouldBe "1:01:01"
		TimeUtils.formatMillis(4155000) shouldBe "1:09:15"
		TimeUtils.formatMillis(4563489) shouldBe "1:16:03"
		TimeUtils.formatMillis(43200000) shouldBe "12:00:00"
	}

	test("TimeUtils.formatMillis() works as a function reference") {
		listOf(59_999L, 3_600_000L).map(TimeUtils::formatMillis) shouldBe listOf("0:59", "1:00:00")
	}

	test("TimeUtils.formatSeconds() uses seconds below a minute, minutes below an hour and hours above") {
		val context = pluralContext()
		TimeUtils.formatSeconds(context, 0) shouldBe "0 seconds"
		TimeUtils.formatSeconds(context, 1) shouldBe "1 second"
		TimeUtils.formatSeconds(context, 59) shouldBe "59 seconds"
		TimeUtils.formatSeconds(context, 60) shouldBe "1 minute"
		TimeUtils.formatSeconds(context, 119) shouldBe "1 minute"
		TimeUtils.formatSeconds(context, 120) shouldBe "2 minutes"
		TimeUtils.formatSeconds(context, 3599) shouldBe "59 minutes"
		TimeUtils.formatSeconds(context, 3600) shouldBe "1 hour"
		TimeUtils.formatSeconds(context, 7199) shouldBe "1 hour"
		TimeUtils.formatSeconds(context, 7200) shouldBe "2 hours"
	}

	context("TimeUtils.getFriendlyDate()") {
		val androidContext = dateContext()

		beforeTest {
			mockkObject(AndroidVersion)
			every { AndroidVersion.isAtLeastN } returns false
		}

		afterTest { unmockkObject(AndroidVersion) }

		fun friendly(date: LocalDateTime, today: LocalDate, relative: Boolean = false) =
			TimeUtils.getFriendlyDate(androidContext, date, relative, today)

		test("today, tomorrow and the weekday within the next 6 days") {
			val today = LocalDate.of(2026, 12, 22)
			friendly(LocalDateTime.of(2026, 12, 22, 23, 59), today) shouldBe "Today"
			friendly(LocalDateTime.of(2026, 12, 23, 0, 0), today) shouldBe "Tomorrow"
			val inTwoDays = LocalDateTime.of(2026, 12, 24, 20, 15)
			friendly(inTwoDays, today) shouldBe weekday(inTwoDays)
			val inSixDays = LocalDateTime.of(2026, 12, 28, 20, 15)
			friendly(inSixDays, today) shouldBe weekday(inSixDays)
			friendly(inSixDays, today, relative = true) shouldBe weekday(inSixDays)
		}

		test("a week or more ahead shows the date, or in x days when relative") {
			val today = LocalDate.of(2026, 12, 22)
			val inSevenDays = LocalDateTime.of(2026, 12, 29, 20, 15)
			friendly(inSevenDays, today) shouldBe fullDate(inSevenDays)
			friendly(inSevenDays, today, relative = true) shouldBe "In 7 days"
		}

		test("past days show the date") {
			val today = LocalDate.of(2026, 12, 22)
			val yesterday = LocalDateTime.of(2026, 12, 21, 20, 15)
			friendly(yesterday, today) shouldBe fullDate(yesterday)
		}

		test("on the 31st of December the next days are tomorrow and weekdays") {
			val today = LocalDate.of(2026, 12, 31)
			friendly(LocalDateTime.of(2027, 1, 1, 0, 30), today) shouldBe "Tomorrow"
			friendly(LocalDateTime.of(2027, 1, 1, 0, 30), today, relative = true) shouldBe "Tomorrow"
			val secondOfJanuary = LocalDateTime.of(2027, 1, 2, 9, 0)
			friendly(secondOfJanuary, today) shouldBe weekday(secondOfJanuary)
			friendly(secondOfJanuary, today) shouldBe "Sat"
			friendly(LocalDateTime.of(2027, 1, 6, 9, 0), today, relative = true) shouldBe "Wed"
			friendly(LocalDateTime.of(2027, 1, 7, 9, 0), today, relative = true) shouldBe "In 7 days"
			friendly(LocalDateTime.of(2027, 1, 9, 9, 0), today, relative = true) shouldBe "In 9 days"
		}

		test("the year end counts days, not days of the year") {
			// One year later on the same day of the year is not today
			val nextYear = LocalDateTime.of(2027, 12, 31, 9, 0)
			friendly(nextYear, LocalDate.of(2026, 12, 31)) shouldBe fullDate(nextYear)
			// A leap day between the dates
			friendly(LocalDateTime.of(2028, 3, 1, 9, 0), LocalDate.of(2028, 2, 28)) shouldBe "Wed"
			friendly(LocalDateTime.of(2028, 12, 31, 9, 0), LocalDate.of(2027, 12, 31), relative = true) shouldBe "In 366 days"
		}
	}
})
