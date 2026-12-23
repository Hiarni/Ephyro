package org.jellyfin.androidtv.ui.settings.screen

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.settings.screen.about.UpdateListButton

/**
 * The first page of the settings: updates on top, then everything that changes the look, then playback and accounts,
 * then the app itself.
 */
@Composable
fun SettingsMainScreen() {
	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.app_name).uppercase()) },
				headingContent = { Text(stringResource(R.string.settings)) },
			)
		}

		item { UpdateListButton() }

		section(R.string.settings_group_look)
		entry(R.drawable.ic_adjust, R.string.pref_interface, R.string.pref_interface_caption, Routes.CUSTOMIZATION)
		entry(R.drawable.ic_house, R.string.home_prefs, R.string.pref_home_caption, Routes.HOME)
		entry(R.drawable.ic_grid, R.string.pref_libraries, R.string.pref_libraries_caption, Routes.LIBRARIES)
		entry(R.drawable.ic_movie, R.string.pref_details_page, R.string.pref_details_page_caption, Routes.CUSTOMIZATION_DETAILS)
		entry(R.drawable.ic_photos, R.string.pref_backdrops, R.string.pref_backdrops_caption, Routes.CUSTOMIZATION_BACKDROPS)
		entry(R.drawable.ic_photos, R.string.pref_screensaver, null, Routes.CUSTOMIZATION_SCREENSAVER)

		section(R.string.settings_group_playback)
		entry(R.drawable.ic_next, R.string.pref_playback, null, Routes.PLAYBACK)
		entry(R.drawable.ic_users, R.string.pref_servers_accounts, null, Routes.AUTHENTICATION)

		section(R.string.settings_group_app)
		entry(R.drawable.ic_upload, R.string.pref_backup, R.string.pref_backup_caption, Routes.BACKUP)
		entry(R.drawable.ic_error, R.string.pref_telemetry_category, null, Routes.TELEMETRY)
		entry(R.drawable.ic_github, R.string.pref_github, R.string.pref_github_caption, Routes.GITHUB)
		entry(R.drawable.ic_ephyro, R.string.pref_about_title, null, Routes.ABOUT)
	}
}

private fun LazyListScope.section(@StringRes title: Int) = item {
	ListSection(headingContent = { Text(stringResource(title)) })
}

private fun LazyListScope.entry(@DrawableRes icon: Int, @StringRes title: Int, @StringRes caption: Int?, route: String) = item {
	val router = LocalRouter.current
	ListButton(
		leadingContent = { Icon(painterResource(icon), contentDescription = null) },
		headingContent = { Text(stringResource(title)) },
		captionContent = caption?.let { { Text(stringResource(it)) } },
		onClick = { router.push(route) },
		modifier = Modifier.focusKey(route),
	)
}
