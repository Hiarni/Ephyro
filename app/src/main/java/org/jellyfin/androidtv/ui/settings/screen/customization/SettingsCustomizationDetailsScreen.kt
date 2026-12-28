package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.settings.composable.SettingsLink
import org.jellyfin.androidtv.ui.settings.composable.SettingsSwitch
import org.jellyfin.androidtv.util.sdk.TrailerUtils
import org.koin.compose.koinInject

/**
 * Everything about the details page: buttons, rows and their sizes, technical details and the trailer app.
 */
@Composable
fun SettingsCustomizationDetailsScreen() {
	val userPreferences = koinInject<UserPreferences>()

	SettingsColumn(
		title = stringResource(R.string.pref_details_page),
		overline = stringResource(R.string.settings),
	) {
		group(R.string.settings_details_content)

		item {
			SettingsLink(
				title = R.string.pref_details_buttons,
				route = Routes.CUSTOMIZATION_DETAILS_BUTTONS,
				caption = stringResource(R.string.pref_details_buttons_description),
			)
		}

		item {
			SettingsLink(
				title = R.string.pref_details_rows,
				route = Routes.CUSTOMIZATION_DETAILS_ROWS,
				caption = stringResource(R.string.pref_details_rows_description),
			)
		}

		item { SettingsSwitch(UserPreferences.castRound, R.string.pref_cast_round, R.string.pref_cast_round_description) }

		item { SettingsSwitch(UserPreferences.episodeStarts, R.string.pref_episode_starts, R.string.pref_episode_starts_description) }

		item { SettingsSwitch(UserPreferences.techDetailsEnabled, R.string.tech_details_enabled, R.string.tech_details_enabled_description) }

		item {
			SettingsLink(
				title = R.string.pref_trailer_player,
				route = Routes.CUSTOMIZATION_TRAILER_PLAYER,
				caption = trailerPlayerLabel(userPreferences[UserPreferences.trailerPlayer]),
			)
		}

		group(R.string.settings_details_sizes)

		items(DetailRowSize.entries) { row ->
			SettingsLink(title = row.title, route = row.route, caption = detailRowSizeLabel(row, userPreferences[row.preference]))
		}
	}
}

@Composable
fun trailerPlayerLabel(player: String): String {
	val context = LocalContext.current
	val players = remember { TrailerUtils.trailerPlayers(context) }
	return when (player) {
		"" -> stringResource(R.string.pref_trailer_player_default)
		TrailerUtils.PLAYER_ASK -> stringResource(R.string.pref_trailer_player_ask)
		else -> players.firstOrNull { it.packageName == player }?.label ?: stringResource(R.string.pref_trailer_player_default)
	}
}
