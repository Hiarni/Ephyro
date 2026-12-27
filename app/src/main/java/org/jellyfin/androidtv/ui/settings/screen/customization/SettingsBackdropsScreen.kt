package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.settings.composable.SettingsLink
import org.jellyfin.androidtv.ui.settings.composable.SettingsSwitch
import org.koin.compose.koinInject

/** Backdrops: on or off, for each row and library on its own, and on the details pages */
@Composable
fun SettingsBackdropsScreen() {
	val userPreferences = koinInject<UserPreferences>()

	SettingsColumn(
		title = stringResource(R.string.pref_backdrops),
		overline = stringResource(R.string.settings),
	) {
		item {
			SettingsLink(
				title = R.string.lbl_show_backdrop,
				route = Routes.CUSTOMIZATION_BACKDROP,
				caption = stringResource(userPreferences[UserPreferences.backdropBehavior].nameRes),
			)
		}

		item {
			SettingsLink(
				title = R.string.backdrop_areas,
				route = Routes.CUSTOMIZATION_BACKDROP_AREAS,
				caption = stringResource(R.string.backdrop_areas_caption),
			)
		}

		item {
			SettingsSwitch(
				preference = UserPreferences.detailsBackdropEnabled,
				title = R.string.pref_details_backdrop,
				description = R.string.pref_details_backdrop_description,
			)
		}
	}
}
