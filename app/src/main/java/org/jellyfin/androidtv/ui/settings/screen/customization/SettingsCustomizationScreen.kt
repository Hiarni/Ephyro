package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.motion.MotionSettings
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.integration.LeanbackChannelWorker
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.settings.screen.navigation.startViewLabel
import org.koin.compose.koinInject

@Composable
fun SettingsCustomizationScreen() {
	val context = LocalContext.current
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	val workManager = koinInject<WorkManager>()
	val leanbackChannelWorkerAvailable = remember(context) { LeanbackChannelWorker.isAvailable(context) }

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.settings).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_interface)) },
			)
		}

		item {
			var appTheme by rememberPreference(userPreferences, UserPreferences.appTheme)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_app_theme)) },
				captionContent = { Text(stringResource(appTheme.nameRes)) },
				onClick = { router.push(Routes.CUSTOMIZATION_THEME) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_THEME)
			)
		}

		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_ui_scale)) },
				captionContent = { Text(uiScaleLabel(userPreferences[UserPreferences.uiScalePercent])) },
				onClick = { router.push(Routes.CUSTOMIZATION_UI_SCALE) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_UI_SCALE)
			)
		}

		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_toolbar)) },
				captionContent = { Text(stringResource(R.string.pref_toolbar_description)) },
				onClick = { router.push(Routes.CUSTOMIZATION_TOOLBAR) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_TOOLBAR)
			)
		}

		item {
			val startView by rememberPreference(userPreferences, UserPreferences.startView)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_start_view)) },
				captionContent = { Text(startViewLabel(startView)) },
				onClick = { router.push(Routes.CUSTOMIZATION_START_VIEW) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_START_VIEW)
			)
		}

		item {
			var clockBehavior by rememberPreference(userPreferences, UserPreferences.clockBehavior)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_clock)) },
				captionContent = { Text("${stringResource(clockBehavior.nameRes)} · ${stringResource(R.string.pref_time_zone)}: ${timeZoneLabel()}") },
				onClick = { router.push(Routes.CUSTOMIZATION_CLOCK) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_CLOCK)
			)
		}

		item {
			val motion by koinInject<MotionSettings>().motion

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_motion)) },
				captionContent = { Text(motionLabel(motion)) },
				onClick = { router.push(Routes.CUSTOMIZATION_MOTION) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_MOTION)
			)
		}

		item {
			var hideSpoilers by rememberPreference(userPreferences, UserPreferences.hideSpoilers)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_hide_spoilers)) },
				trailingContent = { Checkbox(checked = hideSpoilers) },
				captionContent = { Text(stringResource(R.string.pref_hide_spoilers_description)) },
				onClick = { hideSpoilers = !hideSpoilers },
				modifier = Modifier.focusKey("hide_spoilers")
			)
		}

		item {
			var lightModeEnabled by rememberPreference(userPreferences, UserPreferences.lightModeEnabled)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_light_mode)) },
				trailingContent = { Checkbox(checked = lightModeEnabled) },
				captionContent = { Text(stringResource(R.string.pref_light_mode_description)) },
				onClick = { lightModeEnabled = !lightModeEnabled },
				modifier = Modifier.focusKey("light_mode_enabled")
			)
		}

		item {
			var seriesThumbnailsEnabled by rememberPreference(userPreferences, UserPreferences.seriesThumbnailsEnabled)

			ListButton(
				headingContent = { Text(stringResource(R.string.lbl_use_series_thumbnails)) },
				trailingContent = { Checkbox(checked = seriesThumbnailsEnabled) },
				captionContent = { Text(stringResource(R.string.lbl_use_series_thumbnails_description)) },
				onClick = { seriesThumbnailsEnabled = !seriesThumbnailsEnabled },
				modifier = Modifier.focusKey("series_thumbnails_enabled")
			)
		}
	}
}
