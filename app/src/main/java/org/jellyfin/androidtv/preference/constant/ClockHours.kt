package org.jellyfin.androidtv.preference.constant

import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

/** Whether the clock counts to 12 or to 24. */
enum class ClockHours(
	override val nameRes: Int,
) : PreferenceEnum {
	/** As set on the device. */
	DEVICE(R.string.pref_clock_hours_device),
	TWENTY_FOUR(R.string.pref_clock_hours_24),
	TWELVE(R.string.pref_clock_hours_12),
}
