package org.jellyfin.androidtv.ui.base.motion

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import org.jellyfin.androidtv.preference.UserPreferences
import org.koin.compose.koinInject

/** Zoom of the selected cover in percent: not at all up to so much that it still stays clear of the row's title. */
val CARD_ZOOM_RANGE = 100..125
const val CARD_ZOOM_DEFAULT = 120

/** How much moves on the screens. */
@Immutable
data class Motion(
	/** Size of the selected cover in percent of the others. */
	val cardZoom: Int = CARD_ZOOM_DEFAULT,
	/** Pages, pictures and covers change softly instead of at once. */
	val transitions: Boolean = false,
) {
	val cardScale: Float get() = cardZoom / 100f
}

/** The motion settings, read once and shared as [State], so a change shows at once. Main thread only. */
@Stable
class MotionSettings(private val userPreferences: UserPreferences) {
	private val state = mutableStateOf(
		Motion(
			cardZoom = userPreferences[UserPreferences.cardZoom].coerceIn(CARD_ZOOM_RANGE),
			transitions = userPreferences[UserPreferences.transitionsEnabled],
		)
	)

	val motion: State<Motion> get() = state

	fun setCardZoom(percent: Int) {
		val zoom = percent.coerceIn(CARD_ZOOM_RANGE)
		if (zoom == state.value.cardZoom) return
		userPreferences[UserPreferences.cardZoom] = zoom
		state.value = state.value.copy(cardZoom = zoom)
	}

	fun setTransitions(enabled: Boolean) {
		if (enabled == state.value.transitions) return
		userPreferences[UserPreferences.transitionsEnabled] = enabled
		state.value = state.value.copy(transitions = enabled)
	}
}

@Composable
fun transitionsEnabled(): Boolean {
	val motion by koinInject<MotionSettings>().motion
	return motion.transitions
}
