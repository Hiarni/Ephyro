package org.jellyfin.androidtv.ui.settings.screen.playback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.ZoomMode
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject

@Composable
fun SettingsPlaybackZoomModeScreen() {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	var playerZoomMode by rememberPreference(userPreferences, UserPreferences.playerZoomMode)

	SettingsColumn(
		title = stringResource(R.string.default_video_zoom),
		overline = stringResource(R.string.pref_picture_and_sound),
	) {
		items(ZoomMode.entries) { entry ->
			ListButton(
				headingContent = { Text(stringResource(entry.nameRes)) },
				trailingContent = { RadioButton(checked = playerZoomMode == entry) },
				onClick = {
					playerZoomMode = entry
					router.back()
				},
				modifier = Modifier
					.focusKey("zoom_mode_${entry.name}", initialFocus = playerZoomMode == entry)
			)
		}
	}
}
