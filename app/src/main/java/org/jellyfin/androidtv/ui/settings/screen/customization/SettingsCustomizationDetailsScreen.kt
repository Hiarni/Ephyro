package org.jellyfin.androidtv.ui.settings.screen.customization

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
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.util.sdk.TrailerUtils
import org.koin.compose.koinInject

/**
 * Everything about the details page: backdrop, cast, chapters, technical details and the trailer app.
 */
@Composable
fun SettingsCustomizationDetailsScreen() {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_customization).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_details_page)) },
			)
		}

		item {
			var enabled by rememberPreference(userPreferences, UserPreferences.detailsBackdropEnabled)
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_details_backdrop)) },
				trailingContent = { Checkbox(checked = enabled) },
				captionContent = { Text(stringResource(R.string.pref_details_backdrop_description)) },
				onClick = { enabled = !enabled },
				modifier = Modifier.focusKey("details_backdrop_enabled")
			)
		}

		item {
			var enabled by rememberPreference(userPreferences, UserPreferences.castEnabled)
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_cast_enabled)) },
				trailingContent = { Checkbox(checked = enabled) },
				onClick = { enabled = !enabled },
				modifier = Modifier.focusKey("details_cast_enabled")
			)
		}

		item {
			val castSize by rememberPreference(userPreferences, UserPreferences.castSize)
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_cast_size)) },
				captionContent = { Text(castSizeLabel(castSize)) },
				onClick = { router.push(Routes.CUSTOMIZATION_CAST_SIZE) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_CAST_SIZE)
			)
		}

		item {
			var enabled by rememberPreference(userPreferences, UserPreferences.chaptersEnabled)
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_chapters_enabled)) },
				trailingContent = { Checkbox(checked = enabled) },
				onClick = { enabled = !enabled },
				modifier = Modifier.focusKey("details_chapters_enabled")
			)
		}

		item {
			var enabled by rememberPreference(userPreferences, UserPreferences.techDetailsEnabled)
			ListButton(
				headingContent = { Text(stringResource(R.string.tech_details_enabled)) },
				trailingContent = { Checkbox(checked = enabled) },
				captionContent = { Text(stringResource(R.string.tech_details_enabled_description)) },
				onClick = { enabled = !enabled },
				modifier = Modifier.focusKey("tech_details_enabled")
			)
		}

		item {
			val player by rememberPreference(userPreferences, UserPreferences.trailerPlayer)
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_trailer_player)) },
				captionContent = { Text(trailerPlayerLabel(player)) },
				onClick = { router.push(Routes.CUSTOMIZATION_TRAILER_PLAYER) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_TRAILER_PLAYER)
			)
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
