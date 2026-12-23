package org.jellyfin.androidtv.ui.base.clock

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.Immutable
import org.jellyfin.androidtv.preference.constant.ClockHours
import org.jellyfin.androidtv.util.locale
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

private const val HOURS_OF_DIAL = 12
private const val MINUTES = 60
private const val DEGREES_PER_HOUR = 30f
private const val DEGREES_PER_MINUTE = 6f

/** The time a clock shows. [hour] counts to 24, [date] is empty without one. */
@Immutable
data class ClockTime(val hour: Int, val minute: Int, val second: Int, val twelveHours: Boolean = false, val date: String = "") {
	val hourText: String
		get() = (if (twelveHours) (hour + HOURS_OF_DIAL - 1) % HOURS_OF_DIAL + 1 else hour).toString()
	val minuteText: String get() = twoDigits(minute)
	val secondText: String get() = twoDigits(second)

	/** How much of the hour is over, 0 to 1. */
	fun hourProgress(seconds: Boolean): Float = (minute + if (seconds) second / MINUTES.toFloat() else 0f) / MINUTES

	val hourAngle: Float get() = (hour % HOURS_OF_DIAL + minute / MINUTES.toFloat()) * DEGREES_PER_HOUR
	fun minuteAngle(seconds: Boolean): Float = hourProgress(seconds) * MINUTES * DEGREES_PER_MINUTE
	val secondAngle: Float get() = second * DEGREES_PER_MINUTE

	private fun twoDigits(value: Int) = value.toString().padStart(2, '0')
}

/** The time at [now] as [look] shows it, in the time zone of the app. */
internal fun Context.clockTime(look: ClockLook, now: Long): ClockTime {
	val calendar = Calendar.getInstance().apply { timeInMillis = now }
	return ClockTime(
		hour = calendar[Calendar.HOUR_OF_DAY],
		minute = calendar[Calendar.MINUTE],
		// Left out when not shown, so a clock without seconds is only drawn again when the minute changes
		second = if (look.seconds) calendar[Calendar.SECOND] else 0,
		twelveHours = when (look.hours) {
			ClockHours.DEVICE -> !DateFormat.is24HourFormat(this)
			ClockHours.TWENTY_FOUR -> false
			ClockHours.TWELVE -> true
		},
		date = if (look.date) {
			SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEdMMM"), locale).format(Date(now))
		} else "",
	)
}
