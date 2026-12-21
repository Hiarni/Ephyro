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
				headingContent = { Text(stringResource(R.string.pref_customization)) },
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
			var clockBehavior by rememberPreference(userPreferences, UserPreferences.clockBehavior)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_clock_display)) },
				captionContent = { Text(stringResource(clockBehavior.nameRes)) },
				onClick = { router.push(Routes.CUSTOMIZATION_CLOCK) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_CLOCK)
			)
		}

		item {
			var watchedIndicatorBehavior by rememberPreference(userPreferences, UserPreferences.watchedIndicatorBehavior)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_watched_indicator)) },
				captionContent = { Text(stringResource(watchedIndicatorBehavior.nameRes)) },
				onClick = { router.push(Routes.CUSTOMIZATION_WATCHED_INDICATOR) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_WATCHED_INDICATOR)
			)
		}

		item {
			var backdropBehavior by rememberPreference(userPreferences, UserPreferences.backdropBehavior)

			ListButton(
				headingContent = { Text(stringResource(R.string.lbl_show_backdrop)) },
				captionContent = { Text(stringResource(backdropBehavior.nameRes)) },
				onClick = { router.push(Routes.CUSTOMIZATION_BACKDROP) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_BACKDROP)
			)
		}

		item {
			var detailsBackdropEnabled by rememberPreference(userPreferences, UserPreferences.detailsBackdropEnabled)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_details_backdrop)) },
				trailingContent = { Checkbox(checked = detailsBackdropEnabled) },
				captionContent = { Text(stringResource(R.string.pref_details_backdrop_description)) },
				onClick = { detailsBackdropEnabled = !detailsBackdropEnabled },
				modifier = Modifier.focusKey("details_backdrop_enabled")
			)
		}

		item {
			var techDetailsEnabled by rememberPreference(userPreferences, UserPreferences.techDetailsEnabled)

			ListButton(
				headingContent = { Text(stringResource(R.string.tech_details_enabled)) },
				trailingContent = { Checkbox(checked = techDetailsEnabled) },
				captionContent = { Text(stringResource(R.string.tech_details_enabled_description)) },
				onClick = { techDetailsEnabled = !techDetailsEnabled },
				modifier = Modifier.focusKey("tech_details_enabled")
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
			val navigationRepository = koinInject<NavigationRepository>()
			var coverRoundedCorners by rememberPreference(userPreferences, UserPreferences.coverRoundedCorners)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_cover_rounded)) },
				trailingContent = { Checkbox(checked = coverRoundedCorners) },
				captionContent = { Text(stringResource(R.string.pref_cover_rounded_description)) },
				onClick = {
					coverRoundedCorners = !coverRoundedCorners
					// Cards are drawn when rows are built, start over from a fresh home screen
					navigationRepository.reset(Destinations.home, clearHistory = true)
				},
				modifier = Modifier.focusKey("cover_rounded_corners")
			)
		}

		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_cover_spacing)) },
				captionContent = { Text(coverSpacingLabel(userPreferences[UserPreferences.coverSpacing])) },
				onClick = { router.push(Routes.CUSTOMIZATION_COVER_SPACING) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_COVER_SPACING)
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

		if (leanbackChannelWorkerAvailable) item {
			var tvProviderEnabled by rememberPreference(userPreferences, UserPreferences.tvProviderEnabled)

			ListButton(
				headingContent = { Text(stringResource(R.string.tv_provider_enabled)) },
				captionContent = { Text(stringResource(R.string.tv_provider_enabled_description)) },
				trailingContent = { Checkbox(checked = tvProviderEnabled) },
				onClick = {
					tvProviderEnabled = !tvProviderEnabled
					workManager.enqueue(OneTimeWorkRequestBuilder<LeanbackChannelWorker>().build())
				},
				modifier = Modifier.focusKey("leanback_channels_enabled")
			)
		}

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_browsing)) }) }

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_grid), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_libraries)) },
				onClick = { router.push(Routes.LIBRARIES) },
				modifier = Modifier.focusKey(Routes.LIBRARIES)
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_house), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.home_prefs)) },
				onClick = { router.push(Routes.HOME) },
				modifier = Modifier.focusKey(Routes.HOME)
			)
		}
	}
}
