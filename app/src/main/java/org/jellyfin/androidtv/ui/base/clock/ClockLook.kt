package org.jellyfin.androidtv.ui.base.clock

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.ClockBehavior
import org.jellyfin.androidtv.preference.constant.ClockHours
import org.jellyfin.androidtv.preference.constant.ClockStyle
import org.jellyfin.androidtv.preference.constant.FocusFrameColor
import org.jellyfin.androidtv.ui.base.focus.FOCUS_FRAME_HUE_MAX
import org.jellyfin.androidtv.ui.base.focus.focusFrameColor
import org.jellyfin.preference.Preference

/** Where a clock is: each place has a look of its own. */
enum class ClockPlace(val sizes: IntRange, internal val preferences: ClockPreferences) {
	/** The header of every screen and the player. */
	APP(80..150, UserPreferences.clockLook),

	/** The screensaver has room for a large one. */
	SCREENSAVER(80..300, UserPreferences.screensaverClockLook),
}

/** The stored settings of one [ClockLook]. */
class ClockPreferences(
	val style: Preference<ClockStyle>,
	val date: Preference<Boolean>,
	val seconds: Preference<Boolean>,
	val hours: Preference<ClockHours>,
	val size: Preference<Int>,
	val color: Preference<FocusFrameColor>,
	val hue: Preference<Int>,
)

/** What a clock looks like. [size] in percent, [hue] of the custom colour. */
@Immutable
data class ClockLook(
	val style: ClockStyle = ClockStyle.PLAIN,
	val date: Boolean = false,
	val seconds: Boolean = false,
	val hours: ClockHours = ClockHours.DEVICE,
	val size: Int = CLOCK_SIZE_DEFAULT,
	val color: FocusFrameColor = FocusFrameColor.MOON_WHITE,
	val hue: Int = CLOCK_HUE_DEFAULT,
) {
	/** Pure white by default, as the clock of earlier versions was. */
	val drawColor: Color get() = if (color == FocusFrameColor.MOON_WHITE) Color.White else focusFrameColor(color, hue)
}

const val CLOCK_SIZE_DEFAULT = 100
const val CLOCK_HUE_DEFAULT = 255
const val CLOCK_SIZE_STEP = 10

/**
 * The looks of the clocks, read from the preferences once and shared as [State], so a change on the settings page shows at
 * once. Main thread only.
 */
@Stable
class ClockSettings(private val userPreferences: UserPreferences) {
	private val looks = ClockPlace.entries.associateWith { mutableStateOf(read(it)) }

	fun look(place: ClockPlace): State<ClockLook> = looks.getValue(place)

	private val shown = mutableStateOf(userPreferences[UserPreferences.clockBehavior])

	/** Where the clock is to be seen at all. */
	var behavior: ClockBehavior
		get() = shown.value
		set(value) {
			userPreferences[UserPreferences.clockBehavior] = value
			shown.value = value
		}

	private fun read(place: ClockPlace) = with(place.preferences) {
		ClockLook(
			style = userPreferences[style],
			date = userPreferences[date],
			seconds = userPreferences[seconds],
			hours = userPreferences[hours],
			size = userPreferences[size].coerceIn(place.sizes),
			color = userPreferences[color],
			hue = userPreferences[hue].coerceIn(0, FOCUS_FRAME_HUE_MAX),
		)
	}

	fun change(place: ClockPlace, change: (ClockLook) -> ClockLook) {
		val state = looks.getValue(place)
		val old = state.value
		val new = change(old).let {
			it.copy(size = it.size.coerceIn(place.sizes), hue = it.hue.coerceIn(0, FOCUS_FRAME_HUE_MAX))
		}
		if (new == old) return
		with(place.preferences) {
			if (new.style != old.style) userPreferences[style] = new.style
			if (new.date != old.date) userPreferences[date] = new.date
			if (new.seconds != old.seconds) userPreferences[seconds] = new.seconds
			if (new.hours != old.hours) userPreferences[hours] = new.hours
			if (new.size != old.size) userPreferences[size] = new.size
			if (new.color != old.color) userPreferences[color] = new.color
			if (new.hue != old.hue) userPreferences[hue] = new.hue
		}
		state.value = new
	}
}
