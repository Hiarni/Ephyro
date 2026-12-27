package org.jellyfin.androidtv.ui.settings.screen.playback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.BufferLength
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject

@Composable
fun SettingsPlaybackBufferLengthScreen() {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	var bufferLength by rememberPreference(userPreferences, UserPreferences.bufferLength)

	SettingsColumn(
		title = stringResource(R.string.playback_buffer_length),
		overline = stringResource(R.string.pref_picture_and_sound),
	) {
		items(BufferLength.entries) { entry ->
			ListButton(
				headingContent = { Text(stringResource(entry.nameRes)) },
				trailingContent = { RadioButton(checked = bufferLength == entry) },
				onClick = {
					bufferLength = entry
					router.back()
				},
				modifier = Modifier
					.focusKey("buffer_length_${entry.name}", initialFocus = bufferLength == entry)
			)
		}
	}
}
