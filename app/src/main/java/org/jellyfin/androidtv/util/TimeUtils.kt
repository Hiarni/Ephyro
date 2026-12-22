package org.jellyfin.androidtv.util

import android.annotation.SuppressLint
import android.content.Context
import androidx.annotation.VisibleForTesting
import org.jellyfin.androidtv.R
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

object TimeUtils {
	private const val MILLIS_PER_SEC = 1000
	private val MILLIS_PER_MIN = TimeUnit.MINUTES.toMillis(1)
	private val MILLIS_PER_HR = TimeUnit.HOURS.toMillis(1)

	private const val SECS_PER_MIN = 60
	private val SECS_PER_HR = TimeUnit.HOURS.toSeconds(1).toInt()

	private const val DURATION_TIME_FORMAT_NO_HOURS = "%d:%02d"
	private const val DURATION_TIME_FORMAT_WITH_HOURS = "%d:%02d:%02d"

	// Within this many days a date shows its weekday instead of the full date
	private const val WEEKDAY_DAYS = 7

	@JvmStatic
	fun secondsToMillis(seconds: Double): Long = Math.round(seconds * MILLIS_PER_SEC)

	/**
	 * Formats time in milliseconds to hh:mm:ss string format.
	 *
	 * @param millis Time in milliseconds
	 * @return Formatted time
	 */
	@JvmStatic
	@SuppressLint("DefaultLocale")
	fun formatMillis(millis: Long): String {
		val hr = TimeUnit.MILLISECONDS.toHours(millis)
		val min = TimeUnit.MILLISECONDS.toMinutes(millis % MILLIS_PER_HR)
		val sec = TimeUnit.MILLISECONDS.toSeconds(millis % MILLIS_PER_HR % MILLIS_PER_MIN)

		return if (hr > 0) String.format(DURATION_TIME_FORMAT_WITH_HOURS, hr, min, sec)
		else String.format(DURATION_TIME_FORMAT_NO_HOURS, min, sec)
	}

	@JvmStatic
	fun formatSeconds(context: Context, seconds: Int): String = when {
		seconds < SECS_PER_MIN -> context.getQuantityString(R.plurals.seconds, seconds)
		seconds < SECS_PER_HR -> context.getQuantityString(R.plurals.minutes, seconds / SECS_PER_MIN)
		else -> context.getQuantityString(R.plurals.hours, seconds / SECS_PER_HR)
	}

	/**
	 * "Today", "Tomorrow", the weekday within the next days, with [relative] "In x days" after that, otherwise the date.
	 */
	@JvmStatic
	@JvmOverloads
	fun getFriendlyDate(context: Context, dateTime: LocalDateTime, relative: Boolean = false): String =
		getFriendlyDate(context, dateTime, relative, LocalDate.now())

	@VisibleForTesting
	internal fun getFriendlyDate(context: Context, dateTime: LocalDateTime, relative: Boolean, today: LocalDate): String {
		// Whole calendar days, so the 1st of January is "Tomorrow" on the 31st of December
		val days = ChronoUnit.DAYS.between(today, dateTime.toLocalDate())

		return when {
			days == 0L -> context.getString(R.string.lbl_today)
			days == 1L -> context.getString(R.string.lbl_tomorrow)
			days in 2L until WEEKDAY_DAYS -> dateTime.format(DateTimeFormatter.ofPattern("EE", context.locale))
			relative -> context.getString(R.string.lbl_in_x_days, days.toInt())
			else -> context.getDateFormatter().format(dateTime)
		}
	}
}
