package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.compose.foundation.lazy.items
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
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject

// Height of the cast cards in dp, with its label
private val castSizeOptions = listOf(
	100 to R.string.pref_cast_size_small,
	130 to R.string.pref_cast_size_normal,
	170 to R.string.pref_cast_size_large,
	210 to R.string.pref_cast_size_very_large,
)

@Composable
fun castSizeLabel(dp: Int): String = stringResource(
	castSizeOptions.firstOrNull { it.first == dp }?.second ?: R.string.pref_cast_size_normal
)

@Composable
fun SettingsCustomizationCastSizeScreen() {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	var castSize by rememberPreference(userPreferences, UserPreferences.castSize)

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_details_page).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_cast_size)) },
			)
		}

		items(castSizeOptions) { (dp, label) ->
			ListButton(
				headingContent = { Text(stringResource(label)) },
				trailingContent = { RadioButton(checked = castSize == dp) },
				onClick = {
					castSize = dp
					router.back()
				},
				modifier = Modifier.focusKey("cast_size_$dp", initialFocus = castSize == dp)
			)
		}
	}
}
