package org.jellyfin.androidtv.ui.settings.screen.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListMessage
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject

@Composable
fun SettingsHomeSectionScreen(index: Int) {
	val router = LocalRouter.current
	val userSettingPreferences = koinInject<UserSettingPreferences>()
	val sectionPreference = userSettingPreferences.homesections.getOrNull(index)

	if (sectionPreference == null) {
		ListMessage {
			Text("Unknown section $index")
		}

		return
	}

	var sectionType by rememberPreference(userSettingPreferences, sectionPreference)
	val libraryTiles by rememberPreference(koinInject<UserPreferences>(), UserPreferences.homeLibraryTilesEnabled)

	// Books are not supported, their row would stay empty
	SettingsColumn(
		title = stringResource(R.string.home_section_i, index + 1),
		overline = stringResource(R.string.home_prefs),
	) {
		items(HomeSectionType.entries.filter { it != HomeSectionType.RESUME_BOOK || it == sectionType }) { entry ->
			val hint = when (entry) {
				HomeSectionType.LIBRARY_TILES_SMALL,
				HomeSectionType.LIBRARY_BUTTONS -> R.string.home_section_library_hint.takeIf { !libraryTiles }

				HomeSectionType.WATCHLIST -> R.string.home_section_watchlist_hint
				HomeSectionType.FAVORITES -> R.string.home_section_favorites_hint
				else -> null
			}
			ListButton(
				headingContent = { Text(stringResource(entry.nameRes)) },
				captionContent = hint?.let { { Text(stringResource(it)) } },
				trailingContent = { RadioButton(checked = sectionType == entry) },
				onClick = {
					sectionType = entry
					router.back()
				},
				modifier = Modifier
					.focusKey("section_type_${entry.name}", initialFocus = sectionType == entry)
			)
		}
	}
}
