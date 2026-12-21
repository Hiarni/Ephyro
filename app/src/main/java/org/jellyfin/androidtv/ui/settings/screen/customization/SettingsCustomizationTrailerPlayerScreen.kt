package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.util.sdk.TrailerUtils
import org.koin.compose.koinInject

/**
 * Which app opens trailers from the internet: Android's default, ask every time, or one of the installed apps that open
 * YouTube links (YouTube, SmartTube and the like).
 */
@Composable
fun SettingsCustomizationTrailerPlayerScreen() {
	val router = LocalRouter.current
	val context = LocalContext.current
	val userPreferences = koinInject<UserPreferences>()
	var player by rememberPreference(userPreferences, UserPreferences.trailerPlayer)
	val apps = remember { TrailerUtils.trailerPlayers(context) }
	val defaultLabel = stringResource(R.string.pref_trailer_player_default)
	val askLabel = stringResource(R.string.pref_trailer_player_ask)
	val options = listOf("" to defaultLabel, TrailerUtils.PLAYER_ASK to askLabel) + apps.map { it.packageName to it.label }

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_details_page).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_trailer_player)) },
				captionContent = { Text(stringResource(R.string.pref_trailer_player_description)) },
			)
		}

		items(options, key = { it.first.ifEmpty { "default" } }) { (value, label) ->
			ListButton(
				headingContent = { Text(label) },
				captionContent = if (value.contains('.')) ({ Text(value) }) else null,
				trailingContent = { RadioButton(checked = player == value) },
				onClick = {
					player = value
					router.back()
				},
				modifier = Modifier.focusKey("trailer_player_${value.ifEmpty { "default" }}", initialFocus = player == value)
			)
		}
	}
}
