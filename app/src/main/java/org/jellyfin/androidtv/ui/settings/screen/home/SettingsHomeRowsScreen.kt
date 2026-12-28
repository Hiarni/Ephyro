package org.jellyfin.androidtv.ui.settings.screen.home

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
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.PercentSlider
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.tv.card.CardShape
import org.jellyfin.androidtv.ui.tv.home.HOME_ROW_SIZE_RANGE
import org.jellyfin.androidtv.ui.tv.home.HomeRowLook
import org.jellyfin.androidtv.ui.tv.home.HomeRowLooks
import org.koin.compose.koinInject

/** The rows of the home screen, each with the size and shape of its covers. */
@Composable
fun SettingsHomeRowsScreen() {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	val stored by rememberPreference(userPreferences, UserPreferences.homeRowLooks)
	val looks = HomeRowLooks.parse(stored)
	val rows = rememberHomeRowEntries()

	SettingsColumn(
		title = stringResource(R.string.pref_home_rows),
		overline = stringResource(R.string.home_prefs),
		caption = stringResource(R.string.pref_home_rows_description),
	) {
		items(rows, key = { it.key }) { row ->
			val look = looks[row.key] ?: HomeRowLook()
			ListButton(
				headingContent = { Text(row.title) },
				captionContent = {
					Text(
						listOfNotNull(
							"${look.size} %",
							if (row.shaped) stringResource(look.shape.nameRes) else null,
							look.count?.let { stringResource(R.string.pref_latest_count_value, it) },
						).joinToString(" · ")
					)
				},
				onClick = { router.push(Routes.HOME_ROW, mapOf("key" to row.key)) },
				modifier = Modifier.focusKey("home_row_${row.key}"),
			)
		}
	}
}

/** Size and shape of the covers of the home row [key], and how many there are in "Recently added". */
@Composable
fun SettingsHomeRowScreen(key: String) {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	var stored by rememberPreference(userPreferences, UserPreferences.homeRowLooks)
	val row = rememberHomeRowEntries().firstOrNull { it.key == key } ?: return
	val looks = HomeRowLooks.parse(stored)
	val look = looks[key] ?: HomeRowLook()
	fun change(look: HomeRowLook) {
		stored = HomeRowLooks.serialize(looks + (key to look))
	}

	SettingsColumn(
		title = row.title,
		overline = stringResource(R.string.pref_home_rows),
	) {
		item {
			PercentSlider(
				value = look.size,
				range = HOME_ROW_SIZE_RANGE,
				default = (HomeRowLooks.Default[key] ?: HomeRowLook()).size,
				onChange = { change(look.copy(size = it)) },
				headingContent = { Text(stringResource(R.string.lbl_image_size)) },
				modifier = Modifier.focusKey("home_row_size", initialFocus = true),
			)
		}

		if (row.latest) item {
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_latest_count)) },
				captionContent = { Text(latestCountLabel(look.count, userPreferences[UserPreferences.latestCount])) },
				onClick = { router.push(Routes.HOME_ROW_COUNT, mapOf("key" to key)) },
				modifier = Modifier.focusKey("home_row_count"),
			)
		}

		if (row.shaped) {
			group(R.string.pref_card_shape)

			items(CardShape.entries) { shape ->
				ListButton(
					headingContent = { Text(stringResource(shape.nameRes)) },
					trailingContent = { RadioButton(checked = look.shape == shape) },
					onClick = { change(look.copy(shape = shape)) },
					modifier = Modifier.focusKey("home_row_shape_${shape.name}"),
				)
			}
		}
	}
}
