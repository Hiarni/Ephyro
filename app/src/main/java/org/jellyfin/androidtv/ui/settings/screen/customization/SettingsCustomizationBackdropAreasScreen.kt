package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.home.HomeBackdrop
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.tv.home.HomeRowDefs
import org.koin.compose.koinInject

private data class HomeRowEntry(val key: String, val title: String)

/**
 * Backdrop on or off for each single home row (every "Latest in …" row on its own) and for each library.
 */
@Composable
fun SettingsCustomizationBackdropAreasScreen() {
	val userPreferences = koinInject<UserPreferences>()
	val userSettingPreferences = koinInject<UserSettingPreferences>()
	val userRepository = koinInject<UserRepository>()
	val userViewsRepository = koinInject<UserViewsRepository>()
	val views by userViewsRepository.views.collectAsState(initial = emptyList())

	val latestViews = remember(views) {
		HomeRowDefs.latestLibraries(views, userRepository.currentUser.value?.configuration?.latestItemsExcludes.orEmpty())
	}
	val latestKeys = latestViews.map { HomeBackdrop.latestKey(it.id) }
	val latestTitles = latestViews.map { stringResource(R.string.lbl_latest_in, it.name.orEmpty()) }
	val sections = userSettingPreferences.activeHomesections.distinct().filter { it != HomeSectionType.NONE }
	val homeRows = buildList {
		for (section in sections) {
			if (section == HomeSectionType.LATEST_MEDIA) latestKeys.zip(latestTitles).forEach { (key, title) -> add(HomeRowEntry(key, title)) }
			else add(HomeRowEntry(HomeBackdrop.homeKey(section), stringResource(section.nameRes)))
		}
	}
	val libraries = views.filter { userViewsRepository.allowGridView(it.collectionType) }

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_backdrops).uppercase()) },
				headingContent = { Text(stringResource(R.string.backdrop_areas)) },
				captionContent = { Text(stringResource(R.string.backdrop_areas_description)) },
			)
		}

		item { ListSection(headingContent = { Text(stringResource(R.string.home_prefs)) }) }

		items(homeRows, key = { "home_${it.key}" }) { row ->
			var enabled by remember(row.key) { mutableStateOf(HomeBackdrop.isHomeRowEnabled(userPreferences, row.key)) }

			ListButton(
				headingContent = { Text(row.title) },
				trailingContent = { Checkbox(checked = enabled) },
				onClick = {
					enabled = !enabled
					HomeBackdrop.setHomeRowEnabled(userPreferences, row.key, enabled, latestKeys)
				},
				modifier = Modifier.focusKey("backdrop_home_${row.key}")
			)
		}

		if (libraries.isNotEmpty()) {
			item { ListSection(headingContent = { Text(stringResource(R.string.backdrop_areas_libraries)) }) }
		}

		items(libraries, key = { "library_${it.id}" }) { library ->
			var enabled by remember(library.id) { mutableStateOf(HomeBackdrop.isLibraryEnabled(userPreferences, library.id)) }

			ListButton(
				headingContent = { Text(library.name.orEmpty()) },
				trailingContent = { Checkbox(checked = enabled) },
				onClick = {
					enabled = !enabled
					HomeBackdrop.setLibraryEnabled(userPreferences, library.id, enabled)
				},
				modifier = Modifier.focusKey("backdrop_library_${library.id}")
			)
		}
	}
}
