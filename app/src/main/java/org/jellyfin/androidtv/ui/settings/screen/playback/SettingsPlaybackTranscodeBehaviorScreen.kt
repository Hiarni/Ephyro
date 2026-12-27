package org.jellyfin.androidtv.ui.settings.screen.playback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.TranscodeBehavior
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject

@Composable
fun SettingsPlaybackTranscodeBehaviorScreen() {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	var transcodeBehavior by rememberPreference(userPreferences, UserPreferences.transcodeBehavior)

	SettingsColumn(
		title = stringResource(R.string.pref_transcode_behavior),
		overline = stringResource(R.string.pref_picture_and_sound),
	) {
		items(TranscodeBehavior.entries) { entry ->
			ListButton(
				headingContent = { Text(stringResource(entry.nameRes)) },
				trailingContent = { RadioButton(checked = transcodeBehavior == entry) },
				onClick = {
					transcodeBehavior = entry
					router.back()
				},
				modifier = Modifier
					.focusKey("transcode_behavior_${entry.name}", initialFocus = transcodeBehavior == entry)
			)
		}
	}
}
