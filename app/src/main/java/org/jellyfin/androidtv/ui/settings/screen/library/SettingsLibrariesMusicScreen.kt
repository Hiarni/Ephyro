package org.jellyfin.androidtv.ui.settings.screen.library

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.PercentSlider
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.tv.browse.MusicRow
import org.jellyfin.androidtv.ui.tv.home.HOME_ROW_SIZE_DEFAULT
import org.jellyfin.androidtv.ui.tv.home.HOME_ROW_SIZE_RANGE
import org.jellyfin.androidtv.ui.tv.home.HomeRowLook
import org.jellyfin.androidtv.ui.tv.home.HomeRowLooks
import org.koin.compose.koinInject
import java.util.UUID

/** The lists of a music library, each with the suffix its settings are stored with. */
private val lists = listOf(
	R.string.lbl_albums to "AL",
	R.string.lbl_artists to "AR",
)

/** A music library: the size of the covers in each row of its start page, and how its lists look. */
@Composable
fun SettingsLibrariesMusicScreen(itemId: UUID) {
	val router = LocalRouter.current
	val item = rememberBaseItemDto(itemId)
	val userPreferences = koinInject<UserPreferences>()
	var stored by rememberPreference(userPreferences, UserPreferences.musicRowLooks)
	val looks = HomeRowLooks.parse(stored)

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_libraries).uppercase()) },
				headingContent = { Text(item?.name.orEmpty()) },
				captionContent = { Text(stringResource(R.string.pref_music_rows_description)) },
			)
		}

		items(MusicRow.entries, key = { it.key }) { row ->
			val key = row.lookKey(itemId)
			PercentSlider(
				value = (looks[key] ?: HomeRowLook()).size,
				range = HOME_ROW_SIZE_RANGE,
				default = HOME_ROW_SIZE_DEFAULT,
				onChange = { stored = HomeRowLooks.serialize(looks + (key to HomeRowLook(it))) },
				headingContent = { Text(stringResource(row.title).trim()) },
				modifier = Modifier.focusKey("music_row_${row.key}", initialFocus = row == MusicRow.LATEST),
			)
		}

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_music_lists)) }) }

		items(lists) { (title, suffix) ->
			ListButton(
				headingContent = { Text(stringResource(title)) },
				captionContent = { Text(stringResource(R.string.pref_music_lists_description)) },
				onClick = {
					router.push(
						Routes.LIBRARIES_DISPLAY,
						mapOf("itemId" to itemId.toString(), "displayPreferencesId" to "$itemId$suffix")
					)
				},
				modifier = Modifier.focusKey("music_list_$suffix"),
			)
		}
	}
}
