package org.jellyfin.androidtv.ui.settings.screen.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.sdk.model.api.CollectionType
import org.koin.androidx.compose.koinViewModel

/** The view of each library. What all covers have in common is on the page of the covers. */
@Composable
fun SettingsLibrariesScreen() {
	val router = LocalRouter.current
	val viewModel = koinViewModel<SettingsLibrariesScreenViewModel>()
	val userViews by viewModel.userViews.collectAsState()

	SettingsColumn(
		title = stringResource(R.string.pref_libraries),
		overline = stringResource(R.string.settings),
	) {
		items(userViews) { userView ->
			val allowGridView = viewModel.allowGridView(userView.collectionType)
			val displayPreferencesId = userView.displayPreferencesId

			if (userView.collectionType == CollectionType.LIVETV) {
				ListButton(
					leadingContent = { Icon(painterResource(R.drawable.ic_guide), contentDescription = null) },
					headingContent = { Text(userView.name.orEmpty()) },
					onClick = { router.push(Routes.LIVETV_GUIDE_OPTIONS) },
					modifier = Modifier.focusKey(Routes.LIVETV_GUIDE_OPTIONS)
				)
			} else if (userView.collectionType == CollectionType.MUSIC) {
				ListButton(
					leadingContent = { Icon(painterResource(libraryIcon(userView.collectionType)), contentDescription = null) },
					headingContent = { Text(userView.name.orEmpty()) },
					onClick = { router.push(Routes.LIBRARIES_MUSIC, mapOf("itemId" to userView.id.toString())) },
					modifier = Modifier.focusKey("library_${userView.id}")
				)
			} else {
				val canOpen = allowGridView && displayPreferencesId != null

				ListButton(
					leadingContent = { Icon(painterResource(libraryIcon(userView.collectionType)), contentDescription = null) },
					headingContent = { Text(userView.name.orEmpty()) },
					enabled = canOpen,
					onClick = {
						if (canOpen) {
							router.push(
								Routes.LIBRARIES_DISPLAY,
								mapOf("itemId" to userView.id.toString(), "displayPreferencesId" to userView.displayPreferencesId!!)
							)
						}
					},
					modifier = Modifier.focusKey("library_${userView.id}")
				)
			}
		}
	}
}

private fun libraryIcon(type: CollectionType?) = when (type) {
	CollectionType.MOVIES -> R.drawable.ic_movie
	CollectionType.TVSHOWS -> R.drawable.ic_tv
	CollectionType.MUSIC -> R.drawable.ic_album
	CollectionType.BOXSETS -> R.drawable.ic_photos
	CollectionType.HOMEVIDEOS, CollectionType.PHOTOS -> R.drawable.ic_photo
	else -> R.drawable.ic_folder
}
