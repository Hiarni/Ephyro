package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import org.koin.compose.koinInject

// Gap between covers in dp, with its label
private val coverSpacingOptions = listOf(
	0 to R.string.pref_cover_spacing_none,
	4 to R.string.pref_cover_spacing_narrow,
	8 to R.string.pref_cover_spacing_normal,
	12 to R.string.pref_cover_spacing_wide,
	16 to R.string.pref_cover_spacing_very_wide,
)

@Composable
fun coverSpacingLabel(dp: Int): String = stringResource(
	coverSpacingOptions.firstOrNull { it.first == dp }?.second ?: R.string.pref_cover_spacing_normal
)

@Composable
fun SettingsCustomizationCoverSpacingScreen() {
	val userPreferences = koinInject<UserPreferences>()
	val navigationRepository = koinInject<NavigationRepository>()
	var current by remember { mutableIntStateOf(userPreferences[UserPreferences.coverSpacing]) }

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_customization).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_cover_spacing)) },
				captionContent = { Text(stringResource(R.string.pref_cover_spacing_description)) },
			)
		}

		items(coverSpacingOptions) { (dp, label) ->
			ListButton(
				headingContent = { Text(stringResource(label)) },
				trailingContent = { RadioButton(checked = current == dp) },
				onClick = {
					if (dp != current) {
						current = dp
						userPreferences[UserPreferences.coverSpacing] = dp
						// Rows and grids are laid out when they are built, start over from a fresh home screen
						navigationRepository.reset(Destinations.home, clearHistory = true)
					}
				},
				modifier = Modifier.focusKey("cover_spacing_$dp", initialFocus = current == dp)
			)
		}
	}
}
