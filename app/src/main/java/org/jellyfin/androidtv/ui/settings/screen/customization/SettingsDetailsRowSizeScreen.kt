package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.preference.Preference
import org.koin.compose.koinInject

/** The rows of the details page whose cards can be sized, with their heights in dp from small to very large. */
enum class DetailRowSize(
	@StringRes val title: Int,
	val preference: Preference<Int>,
	val heights: List<Int>,
	val route: String,
) {
	CAST(R.string.pref_cast_size, UserPreferences.castSize, listOf(100, 130, 170, 210), Routes.CUSTOMIZATION_CAST_SIZE),
	CHAPTERS(R.string.pref_chapter_size, UserPreferences.chapterSize, listOf(95, 120, 155, 190), Routes.CUSTOMIZATION_CHAPTER_SIZE),
	SIMILAR(R.string.pref_similar_size, UserPreferences.similarSize, listOf(120, 150, 190, 230), Routes.CUSTOMIZATION_SIMILAR_SIZE),
}

private val labels = listOf(
	R.string.pref_cast_size_small,
	R.string.pref_cast_size_normal,
	R.string.pref_cast_size_large,
	R.string.pref_cast_size_very_large,
)

@Composable
fun detailRowSizeLabel(row: DetailRowSize, height: Int): String {
	val index = row.heights.indexOf(height).takeIf { it >= 0 } ?: row.heights.indexOf(row.preference.defaultValue)
	return stringResource(labels[index])
}

@Composable
fun SettingsDetailsRowSizeScreen(row: DetailRowSize) {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	var size by rememberPreference(userPreferences, row.preference)

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_details_page).uppercase()) },
				headingContent = { Text(stringResource(row.title)) },
			)
		}

		items(row.heights) { height ->
			ListButton(
				headingContent = { Text(detailRowSizeLabel(row, height)) },
				captionContent = if (height == row.preference.defaultValue) {
					{ Text(stringResource(R.string.pref_size_default)) }
				} else null,
				trailingContent = { RadioButton(checked = size == height) },
				onClick = {
					size = height
					router.back()
				},
				modifier = Modifier.focusKey("${row.route}/$height", initialFocus = size == height)
			)
		}
	}
}
