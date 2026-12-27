package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.motion.MotionSettings
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.settings.composable.SettingsLink
import org.jellyfin.androidtv.ui.settings.composable.SettingsSwitch
import org.koin.compose.koinInject

/** What the whole app looks like: colours, size, clock and how much moves. */
@Composable
fun SettingsCustomizationScreen() {
	val userPreferences = koinInject<UserPreferences>()

	SettingsColumn(
		title = stringResource(R.string.pref_interface),
		overline = stringResource(R.string.settings),
	) {
		item {
			SettingsLink(
				title = R.string.pref_app_theme,
				route = Routes.CUSTOMIZATION_THEME,
				caption = stringResource(userPreferences[UserPreferences.appTheme].nameRes),
			)
		}

		item {
			SettingsLink(
				title = R.string.pref_ui_scale,
				route = Routes.CUSTOMIZATION_UI_SCALE,
				caption = uiScaleLabel(userPreferences[UserPreferences.uiScalePercent]),
			)
		}

		item {
			val behavior = stringResource(userPreferences[UserPreferences.clockBehavior].nameRes)
			SettingsLink(
				title = R.string.pref_clock,
				route = Routes.CUSTOMIZATION_CLOCK,
				caption = "$behavior · ${stringResource(R.string.pref_time_zone)}: ${timeZoneLabel()}",
			)
		}

		item {
			val settings = koinInject<MotionSettings>()
			val motion by settings.motion

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_transitions)) },
				trailingContent = { Checkbox(checked = motion.transitions) },
				captionContent = { Text(stringResource(R.string.pref_transitions_description)) },
				onClick = { settings.setTransitions(!motion.transitions) },
				modifier = Modifier.focusKey("transitions_enabled")
			)
		}

		item { SettingsSwitch(UserPreferences.lightModeEnabled, R.string.pref_light_mode, R.string.pref_light_mode_description) }
	}
}
