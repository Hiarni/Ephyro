package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.settings.composable.SortableListButton
import org.jellyfin.androidtv.ui.tv.details.DetailAction
import org.jellyfin.androidtv.ui.tv.details.DetailLayout
import org.jellyfin.androidtv.ui.tv.details.DetailRowKind
import org.jellyfin.androidtv.util.StoredOrder
import org.koin.compose.koinInject

/** Order and visibility of the buttons on the details pages. */
@Composable
fun SettingsDetailsButtonsScreen() {
	val userPreferences = koinInject<UserPreferences>()
	var order by rememberPreference(userPreferences, UserPreferences.detailButtonsOrder)
	var hidden by rememberPreference(userPreferences, UserPreferences.detailButtonsHidden)
	val layout = DetailLayout(StoredOrder.parse(order), StoredOrder.parse(hidden).toSet())
	val keys = DetailLayout.buttons.map { it.name }

	SettingsColumn {
		item(key = "title") {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_details_page).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_details_buttons)) },
				captionContent = { Text(stringResource(R.string.sortable_hint)) },
			)
		}

		itemsIndexed(layout.ordered(DetailLayout.buttons) { it.name }, key = { _, action -> action.name }) { index, action ->
			val fixed = action in DetailLayout.fixedButtons
			val shown = action.name !in layout.hidden
			SortableListButton(
				index = index,
				checked = if (fixed) null else shown,
				onMove = { by -> order = StoredOrder.serialize(layout.move(keys, action.name, by).order) },
				onClick = { if (!fixed) hidden = StoredOrder.serialize(layout.withHidden(action.name, shown).hidden) },
				headingContent = { Text(stringResource(if (action == DetailAction.RESUME) R.string.lbl_continue_watching else action.text)) },
				modifier = Modifier.focusKey("details_button_${action.name}"),
			)
		}
	}
}

/** Order and visibility of the rows on the details pages. */
@Composable
fun SettingsDetailsRowsScreen() {
	val userPreferences = koinInject<UserPreferences>()
	var order by rememberPreference(userPreferences, UserPreferences.detailRowsOrder)
	var hidden by rememberPreference(userPreferences, UserPreferences.detailRowsHidden)
	var cast by rememberPreference(userPreferences, UserPreferences.castEnabled)
	var chapters by rememberPreference(userPreferences, UserPreferences.chaptersEnabled)
	val layout = DetailLayout(StoredOrder.parse(order), StoredOrder.parse(hidden).toSet())
	val keys = DetailRowKind.entries.map { it.key }

	SettingsColumn {
		item(key = "title") {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_details_page).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_details_rows)) },
				captionContent = { Text(stringResource(R.string.sortable_hint)) },
			)
		}

		itemsIndexed(layout.ordered(DetailRowKind.entries) { it.key }, key = { _, row -> row.key }) { index, row ->
			val shown = when (row) {
				DetailRowKind.CAST -> cast
				DetailRowKind.CHAPTERS -> chapters
				else -> row.key !in layout.hidden
			}
			SortableListButton(
				index = index,
				checked = shown,
				onMove = { by -> order = StoredOrder.serialize(layout.move(keys, row.key, by).order) },
				onClick = {
					when (row) {
						DetailRowKind.CAST -> cast = !shown
						DetailRowKind.CHAPTERS -> chapters = !shown
						else -> hidden = StoredOrder.serialize(layout.withHidden(row.key, shown).hidden)
					}
				},
				headingContent = { Text(stringResource(row.nameRes)) },
				modifier = Modifier.focusKey("details_row_${row.key}"),
			)
		}
	}
}
