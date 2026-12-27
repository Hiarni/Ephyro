package org.jellyfin.androidtv.ui.settings.screen.playback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.StillWatchingBehavior
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject

@Composable
fun SettingsPlaybackInactivityPromptScreen() {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	var stillWatchingBehavior by rememberPreference(userPreferences, UserPreferences.stillWatchingBehavior)

	SettingsColumn(
		title = stringResource(R.string.pref_playback_inactivity_prompt),
		overline = stringResource(R.string.pref_player_and_controls),
	) {
		items(StillWatchingBehavior.entries) { entry ->
			ListButton(
				headingContent = { Text(stringResource(entry.nameRes)) },
				trailingContent = { RadioButton(checked = stillWatchingBehavior == entry) },
				onClick = {
					stillWatchingBehavior = entry
					router.back()
				},
				modifier = Modifier
					.focusKey("inactivity_prompt_${entry.name}", initialFocus = stillWatchingBehavior == entry)
			)
		}
	}
}
