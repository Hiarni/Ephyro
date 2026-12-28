package org.jellyfin.androidtv.ui.settings.screen.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.work.WorkManager
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.integration.LeanbackChannelWorker
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.settings.composable.SettingsLink
import org.koin.compose.koinInject

@Composable
fun SettingsHomeScreen() {
	val context = LocalContext.current
	val workManager = koinInject<WorkManager>()
	val leanbackChannelWorkerAvailable = remember(context) { LeanbackChannelWorker.isAvailable(context) }
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	val userSettingPreferences = koinInject<UserSettingPreferences>()

	SettingsColumn(
		title = stringResource(R.string.home_prefs),
		overline = stringResource(R.string.settings),
	) {
		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_home_rows)) },
				captionContent = { Text(stringResource(R.string.pref_home_rows_description)) },
				onClick = { router.push(Routes.HOME_ROWS) },
				modifier = Modifier.focusKey(Routes.HOME_ROWS)
			)
		}

		item {
			var homeLibraryTilesEnabled by rememberPreference(userPreferences, UserPreferences.homeLibraryTilesEnabled)

			ListButton(
				headingContent = { Text(stringResource(R.string.home_library_tiles)) },
				captionContent = { Text(stringResource(R.string.home_library_tiles_description)) },
				trailingContent = { Checkbox(checked = homeLibraryTilesEnabled) },
				onClick = { homeLibraryTilesEnabled = !homeLibraryTilesEnabled },
				modifier = Modifier.focusKey("home_library_tiles")
			)
		}

		item {
			var homeResumeStarts by rememberPreference(userPreferences, UserPreferences.homeResumeStarts)

			ListButton(
				headingContent = { Text(stringResource(R.string.home_resume_starts)) },
				captionContent = { Text(stringResource(R.string.home_resume_starts_description)) },
				trailingContent = { Checkbox(checked = homeResumeStarts) },
				onClick = { homeResumeStarts = !homeResumeStarts },
				modifier = Modifier.focusKey("home_resume_starts")
			)
		}

		group(R.string.lbl_latest)

		item {
			SettingsLink(
				title = R.string.pref_latest_count,
				route = Routes.HOME_LATEST_COUNT,
				caption = stringResource(R.string.pref_latest_count_value, userPreferences[UserPreferences.latestCount]),
			)
		}

		item { LatestWatchedSwitch() }

		group(R.string.settings_home_order)

		itemsIndexed(userSettingPreferences.homesections) { index, section ->
			ListButton(
				headingContent = { Text(stringResource(R.string.home_section_i, index + 1)) },
				captionContent = { Text(stringResource(userSettingPreferences[section].nameRes)) },
				onClick = { router.push(Routes.HOME_SECTION, mapOf("index" to index.toString())) },
				modifier = Modifier.focusKey("home_section_$index")
			)
		}

		group(R.string.lbl_next_up)

		item {
			val homeNextUpMaxDays by rememberPreference(userPreferences, UserPreferences.homeNextUpMaxDays)
			val options = getNextUpCutoffOptions()
			val selectedCaption = options.firstOrNull { it.first == homeNextUpMaxDays }?.second
				?: stringResource(R.string.home_next_up_max_days_disabled)

			ListButton(
				headingContent = { Text(stringResource(R.string.home_next_up_max_days)) },
				captionContent = { Text(selectedCaption) },
				onClick = { router.push(Routes.HOME_NEXT_UP_CUTOFF) },
				modifier = Modifier.focusKey(Routes.HOME_NEXT_UP_CUTOFF)
			)
		}

		if (leanbackChannelWorkerAvailable) item {
			var tvProviderEnabled by rememberPreference(userPreferences, UserPreferences.tvProviderEnabled)

			ListButton(
				headingContent = { Text(stringResource(R.string.tv_provider_enabled)) },
				captionContent = { Text(stringResource(R.string.tv_provider_enabled_description)) },
				trailingContent = { Checkbox(checked = tvProviderEnabled) },
				onClick = {
					tvProviderEnabled = !tvProviderEnabled
					LeanbackChannelWorker.onSettingChanged(context, workManager, userPreferences)
				},
				modifier = Modifier.focusKey("leanback_channels_enabled")
			)
		}
	}
}
