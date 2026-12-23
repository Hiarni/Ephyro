package org.jellyfin.androidtv.ui.settings.screen.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.LibraryPreferences
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject
import java.util.UUID

@Composable
fun SettingsLibrariesDisplayScreen(itemId: UUID, displayPreferencesId: String) {
	val router = LocalRouter.current
	val userViewsRepository = koinInject<UserViewsRepository>()
	val preferencesRepository = koinInject<PreferencesRepository>()
	val item = rememberBaseItemDto(itemId)
	val libraryPreferences = rememberLibraryPreferences(displayPreferencesId) ?: return

	val allowViewSelection = item != null && userViewsRepository.allowViewSelection(item.collectionType)

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_libraries).uppercase()) },
				headingContent = { Text(item?.name.orEmpty()) },
			)
		}

		item {
			// Read again whenever a library setting was saved, e.g. by the cover size page closing after this page came back
			val revision by preferencesRepository.libraryPreferencesRevision.collectAsState()
			val posterSize = remember(libraryPreferences, revision) { libraryPreferences[LibraryPreferences.posterSize] }
			val posterScale = remember(libraryPreferences, revision) { libraryPreferences[LibraryPreferences.posterScale] }

			ListButton(
				headingContent = { Text(stringResource(R.string.lbl_image_size)) },
				captionContent = {
					Text(
						if (posterScale == 100) stringResource(posterSize.nameRes)
						else "${stringResource(posterSize.nameRes)} · $posterScale %"
					)
				},
				onClick = {
					router.push(
						Routes.LIBRARIES_DISPLAY_IMAGE_SIZE,
						mapOf("itemId" to itemId.toString(), "displayPreferencesId" to displayPreferencesId)
					)
				},
				modifier = Modifier.focusKey(Routes.LIBRARIES_DISPLAY_IMAGE_SIZE, initialFocus = true)
			)
		}

		item {
			val imageType by rememberLibraryPreference(libraryPreferences, LibraryPreferences.imageType)

			ListButton(
				headingContent = { Text(stringResource(R.string.lbl_image_type)) },
				captionContent = { Text(stringResource(imageType.nameRes)) },
				onClick = {
					router.push(
						Routes.LIBRARIES_DISPLAY_IMAGE_TYPE,
						mapOf("itemId" to itemId.toString(), "displayPreferencesId" to displayPreferencesId)
					)
				},
				modifier = Modifier.focusKey(Routes.LIBRARIES_DISPLAY_IMAGE_TYPE)
			)
		}

		item {
			val gridDirection by rememberLibraryPreference(libraryPreferences, LibraryPreferences.gridDirection)

			ListButton(
				headingContent = { Text(stringResource(R.string.grid_direction)) },
				captionContent = { Text(stringResource(gridDirection.nameRes)) },
				onClick = {
					router.push(
						Routes.LIBRARIES_DISPLAY_GRID,
						mapOf("itemId" to itemId.toString(), "displayPreferencesId" to displayPreferencesId)
					)
				},
				modifier = Modifier.focusKey(Routes.LIBRARIES_DISPLAY_GRID)
			)
		}

		item {
			val titles by rememberLibraryPreference(libraryPreferences, LibraryPreferences.cardTitles)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_card_titles)) },
				captionContent = { Text(stringResource(titles.nameRes)) },
				onClick = {
					router.push(
						Routes.LIBRARIES_DISPLAY_TITLES,
						mapOf("itemId" to itemId.toString(), "displayPreferencesId" to displayPreferencesId)
					)
				},
				modifier = Modifier.focusKey(Routes.LIBRARIES_DISPLAY_TITLES)
			)
		}

		if (allowViewSelection) item {
			var enableSmartScreen by rememberLibraryPreference(libraryPreferences, LibraryPreferences.enableSmartScreen)

			ListButton(
				headingContent = { Text(stringResource(R.string.enable_smart_view)) },
				trailingContent = { Checkbox(checked = enableSmartScreen) },
				captionContent = { Text(stringResource(R.string.enable_smart_view_description)) },
				onClick = { enableSmartScreen = !enableSmartScreen },
				modifier = Modifier.focusKey("enable_smart_view")
			)
		}
	}
}
