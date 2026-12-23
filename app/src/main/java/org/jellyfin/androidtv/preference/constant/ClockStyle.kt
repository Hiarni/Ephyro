package org.jellyfin.androidtv.preference.constant

import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

/** What the clock looks like. */
enum class ClockStyle(
	override val nameRes: Int,
) : PreferenceEnum {
	/** The digits of earlier versions. */
	PLAIN(R.string.pref_clock_style_plain),

	/** Large, very thin digits. */
	THIN(R.string.pref_clock_style_thin),

	/** Larger, strong digits. */
	BOLD(R.string.pref_clock_style_bold),

	/** In a rounded field with an edge. */
	PILL(R.string.pref_clock_style_pill),

	/** The hour above the minutes. */
	STACKED(R.string.pref_clock_style_stacked),

	/** A ring around the time that fills with the hour. */
	RING(R.string.pref_clock_style_ring),

	/** A dial with hands. */
	ANALOG(R.string.pref_clock_style_analog),

	/** Digits of one width with a dot between them. */
	DOTS(R.string.pref_clock_style_dots),
}
