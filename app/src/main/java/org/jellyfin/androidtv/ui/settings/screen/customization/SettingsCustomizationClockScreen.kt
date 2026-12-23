package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.ClockBehavior
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.clock.ClockPlace
import org.jellyfin.androidtv.ui.base.clock.ClockSettings
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject

@Composable
fun SettingsCustomizationClockScreen() {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	val clockSettings = koinInject<ClockSettings>()
	var clockBehavior by rememberPreference(userPreferences, UserPreferences.clockBehavior)

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_interface).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_clock)) },
			)
		}

		items(ClockPlace.entries) { place ->
			val look by clockSettings.look(place)
			ListButton(
				headingContent = {
					Text(stringResource(if (place == ClockPlace.APP) R.string.pref_clock_look else R.string.pref_clock_screensaver))
				},
				captionContent = { Text(clockLookLabel(look)) },
				onClick = { router.push(Routes.CUSTOMIZATION_CLOCK_LOOK, mapOf("place" to place.name)) },
				modifier = Modifier.focusKey("clock_look_${place.name}"),
			)
		}

		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_time_zone)) },
				captionContent = { Text(timeZoneLabel()) },
				onClick = { router.push(Routes.CUSTOMIZATION_TIME_ZONE) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_TIME_ZONE)
			)
		}

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_clock_display)) }) }

		items(ClockBehavior.entries) { entry ->
			ListButton(
				headingContent = { Text(stringResource(entry.nameRes)) },
				trailingContent = { RadioButton(checked = clockBehavior == entry) },
				onClick = {
					clockBehavior = entry
					router.back()
				},
				modifier = Modifier
					.focusKey("clock_behavior_${entry.name}", initialFocus = clockBehavior == entry)
			)
		}
	}
}
