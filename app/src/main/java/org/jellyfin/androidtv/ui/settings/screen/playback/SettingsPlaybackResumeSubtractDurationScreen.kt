package org.jellyfin.androidtv.ui.settings.screen.playback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject

@Composable
fun SettingsPlaybackResumeSubtractDurationScreen() {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	var resumeSubtractDuration by rememberPreference(userPreferences, UserPreferences.resumeSubtractDuration)
	val options = getResumeSubtractDurationOptions()

	SettingsColumn(
		title = stringResource(R.string.lbl_resume_preroll),
		overline = stringResource(R.string.pref_player_and_controls),
	) {
		items(options.toList()) { (value, label) ->
			ListButton(
				headingContent = { Text(label) },
				trailingContent = { RadioButton(checked = resumeSubtractDuration == value) },
				onClick = {
					resumeSubtractDuration = value
					router.back()
				},
				modifier = Modifier
					.focusKey("resume_subtract_duration_$value", initialFocus = resumeSubtractDuration == value)
			)
		}
	}
}
