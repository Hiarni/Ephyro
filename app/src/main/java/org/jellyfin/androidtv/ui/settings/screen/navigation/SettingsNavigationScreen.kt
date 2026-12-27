package org.jellyfin.androidtv.ui.settings.screen.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.StartView
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.settings.composable.SettingsLink
import org.jellyfin.androidtv.ui.settings.composable.SortableListButton
import org.jellyfin.androidtv.ui.shared.toolbar.ToolbarEntry
import org.jellyfin.androidtv.ui.shared.toolbar.ToolbarSettings
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.compose.koinInject

/** Where the app starts and what the bar at the top has. */
@Composable
fun SettingsNavigationScreen() {
	val userPreferences = koinInject<UserPreferences>()

	SettingsColumn(
		title = stringResource(R.string.pref_navigation),
		overline = stringResource(R.string.settings),
	) {
		item {
			SettingsLink(
				title = R.string.pref_toolbar,
				route = Routes.CUSTOMIZATION_TOOLBAR,
				caption = stringResource(R.string.pref_toolbar_description),
			)
		}

		item {
			SettingsLink(
				title = R.string.pref_start_view,
				route = Routes.CUSTOMIZATION_START_VIEW,
				caption = startViewLabel(userPreferences[UserPreferences.startView]),
			)
		}
	}
}

@Composable
private fun rememberLibraries(): Collection<BaseItemDto> {
	val userViewsRepository = koinInject<UserViewsRepository>()
	val libraries by remember { userViewsRepository.views }.collectAsState(remember { userViewsRepository.knownViews })
	return libraries
}

@Composable
private fun toolbarEntryName(entry: ToolbarEntry): String = when (entry) {
	ToolbarEntry.Home -> stringResource(R.string.lbl_home)
	ToolbarEntry.Favorites -> stringResource(R.string.lbl_favorites)
	ToolbarEntry.Watchlist -> stringResource(R.string.watchlist)
	ToolbarEntry.Search -> stringResource(R.string.lbl_search)
	is ToolbarEntry.Library -> entry.item.name.orEmpty()
}

/** Order and visibility of the buttons at the top. */
@Composable
fun SettingsToolbarScreen() {
	val settings = koinInject<ToolbarSettings>()
	val choice by settings.choice
	val libraries = rememberLibraries()
	val entries = remember(choice, libraries) { choice.ordered(libraries) }

	SettingsColumn(
		title = stringResource(R.string.pref_toolbar),
		overline = stringResource(R.string.pref_navigation),
		caption = stringResource(R.string.sortable_hint),
	) {
		itemsIndexed(entries, key = { _, entry -> entry.key }) { index, entry ->
			val fixed = entry == ToolbarEntry.Home
			val hidden = choice.isHidden(entry)
			SortableListButton(
				index = index,
				checked = if (fixed) null else !hidden,
				onMove = { by -> settings.move(libraries, entry, by) },
				onClick = { if (!fixed) settings.setHidden(entry, !hidden) },
				headingContent = { Text(toolbarEntryName(entry)) },
				captionContent = if (fixed) {
					{ Text(stringResource(R.string.pref_toolbar_home_fixed)) }
				} else null,
				modifier = Modifier.focusKey("toolbar_${entry.key}"),
			)
		}
	}
}

/** The name of the view the app opens with. */
@Composable
fun startViewLabel(key: String): String = when (key) {
	StartView.HOME -> stringResource(R.string.lbl_home)
	StartView.FAVORITES -> stringResource(R.string.lbl_favorites)
	else -> rememberLibraries().firstOrNull { it.id.toString() == key }?.name ?: stringResource(R.string.lbl_home)
}

/** The view the app opens with: home, favorites or one of the libraries. */
@Composable
fun SettingsStartViewScreen() {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	var startView by rememberPreference(userPreferences, UserPreferences.startView)
	val libraries = rememberLibraries()
	val home = stringResource(R.string.lbl_home)
	val favorites = stringResource(R.string.lbl_favorites)
	val options = remember(libraries, home, favorites) {
		listOf(StartView.HOME to home, StartView.FAVORITES to favorites) + libraries.map { it.id.toString() to it.name.orEmpty() }
	}
	// A library that is gone opens the home screen
	val selected = if (options.any { it.first == startView }) startView else StartView.HOME

	SettingsColumn(
		title = stringResource(R.string.pref_start_view),
		overline = stringResource(R.string.pref_navigation),
		caption = stringResource(R.string.pref_start_view_description),
	) {
		items(options, key = { it.first }) { (key, name) ->
			ListButton(
				headingContent = { Text(name) },
				trailingContent = { RadioButton(checked = selected == key) },
				onClick = {
					startView = key
					router.back()
				},
				modifier = Modifier.focusKey("start_view_$key", initialFocus = selected == key),
			)
		}
	}
}
