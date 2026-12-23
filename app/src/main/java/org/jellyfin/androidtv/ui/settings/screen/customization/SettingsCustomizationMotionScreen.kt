package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.base.motion.CARD_ZOOM_DEFAULT
import org.jellyfin.androidtv.ui.base.motion.CARD_ZOOM_RANGE
import org.jellyfin.androidtv.ui.base.motion.Motion
import org.jellyfin.androidtv.ui.base.motion.MotionSettings
import org.jellyfin.androidtv.ui.settings.composable.PercentSlider
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.koin.compose.koinInject

@Composable
fun motionLabel(motion: Motion): String {
	val zoom = "${stringResource(R.string.pref_card_zoom)}: ${motion.cardZoom - 100} %"
	return if (motion.transitions) zoom else "$zoom · ${stringResource(R.string.pref_transitions_off)}"
}

/** How far the selected cover grows and whether pages and pictures change softly. */
@Composable
fun SettingsCustomizationMotionScreen() {
	val settings = koinInject<MotionSettings>()
	val motion by settings.motion

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_interface).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_motion)) },
			)
		}

		item {
			PercentSlider(
				value = motion.cardZoom,
				range = CARD_ZOOM_RANGE,
				default = CARD_ZOOM_DEFAULT,
				step = 1,
				offset = 100,
				onChange = settings::setCardZoom,
				headingContent = { Text(stringResource(R.string.pref_card_zoom)) },
				captionContent = { Text(stringResource(R.string.pref_card_zoom_description)) },
				modifier = Modifier.focusKey("card_zoom", initialFocus = true),
			)
		}

		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_transitions)) },
				trailingContent = { Checkbox(checked = motion.transitions) },
				captionContent = { Text(stringResource(R.string.pref_transitions_description)) },
				onClick = { settings.setTransitions(!motion.transitions) },
				modifier = Modifier.focusKey("transitions_enabled")
			)
		}
	}
}
