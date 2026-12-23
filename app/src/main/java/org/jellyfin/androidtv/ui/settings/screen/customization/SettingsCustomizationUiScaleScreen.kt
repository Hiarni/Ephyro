package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.util.UiScale
import org.koin.compose.koinInject

@Composable
fun uiScaleLabel(percent: Int): String =
	if (percent == UserPreferences.uiScalePercent.defaultValue) stringResource(R.string.pref_ui_scale_default, percent)
	else stringResource(R.string.pref_ui_scale_value, percent)

@Composable
fun SettingsCustomizationUiScaleScreen() {
	val activity = LocalActivity.current
	val userPreferences = koinInject<UserPreferences>()
	val navigationRepository = koinInject<NavigationRepository>()
	val current = userPreferences[UserPreferences.uiScalePercent]

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_interface).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_ui_scale)) },
				captionContent = { Text(stringResource(R.string.pref_ui_scale_description)) },
			)
		}

		items(UiScale.options) { percent ->
			ListButton(
				headingContent = { Text(uiScaleLabel(percent)) },
				trailingContent = { RadioButton(checked = current == percent) },
				onClick = {
					if (percent != current) {
						userPreferences[UserPreferences.uiScalePercent] = percent
						// The density is set when an activity starts, so it has to start again to use the new size. Starting
						// over from the home screen keeps the screen history from pointing at pages that are gone after that.
						navigationRepository.reset(Destinations.home, clearHistory = true)
						activity?.recreate()
					}
				},
				modifier = Modifier.focusKey("ui_scale_$percent", initialFocus = current == percent)
			)
		}
	}
}
