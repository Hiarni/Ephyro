package org.jellyfin.androidtv.ui.settings.screen.library

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.CardTitles
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.LibraryPreferences
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.koin.compose.koinInject
import java.util.UUID

@Composable
fun SettingsLibrariesDisplayTitlesScreen(itemId: UUID, displayPreferencesId: String) {
	val item = rememberBaseItemDto(itemId)
	val libraryPreferences = rememberLibraryPreferences(displayPreferencesId) ?: return
	val preferencesRepository = koinInject<PreferencesRepository>()
	val userViewsRepository = koinInject<UserViewsRepository>()
	val scope = rememberCoroutineScope()
	var titles by rememberLibraryPreference(libraryPreferences, LibraryPreferences.cardTitles)
	var appliedTo by remember { mutableStateOf<Int?>(null) }

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(item?.name.orEmpty().uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_card_titles)) },
			)
		}

		items(CardTitles.entries) { entry ->
			ListButton(
				headingContent = { Text(stringResource(entry.nameRes)) },
				captionContent = if (entry == CardTitles.AUTO) {
					{ Text(stringResource(R.string.pref_card_titles_auto_description)) }
				} else null,
				trailingContent = { RadioButton(checked = titles == entry) },
				onClick = {
					titles = entry
					appliedTo = null
				},
				modifier = Modifier
					.focusKey("card_titles_${entry.name}", initialFocus = titles == entry)
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_grid), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_poster_scale_apply_all)) },
				captionContent = {
					Text(
						appliedTo?.let { pluralStringResource(R.plurals.pref_poster_scale_applied, it, it) }
							?: stringResource(R.string.pref_card_titles_apply_all_description)
					)
				},
				onClick = {
					scope.launch {
						appliedTo = applyToAllLibraries(userViewsRepository, preferencesRepository) { preferences ->
							preferences[LibraryPreferences.cardTitles] = titles
						}
					}
				},
				modifier = Modifier.focusKey("card_titles_apply_all")
			)
		}
	}
}
