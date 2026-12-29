package org.jellyfin.androidtv.ui.settings.screen.home

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.repository.UserConfigurationRepository
import org.jellyfin.androidtv.data.repository.latestWatched
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.tv.home.HomeRowLook
import org.jellyfin.androidtv.ui.tv.home.HomeRowLooks
import org.jellyfin.androidtv.ui.tv.home.LATEST_COUNTS
import org.koin.compose.koinInject
import timber.log.Timber

/** How many titles all "Recently added" rows show. */
@Composable
fun SettingsHomeLatestCountScreen() {
	val router = LocalRouter.current
	var count by rememberPreference(koinInject<UserPreferences>(), UserPreferences.latestCount)

	SettingsColumn(
		title = stringResource(R.string.pref_latest_count),
		overline = stringResource(R.string.lbl_latest),
		caption = stringResource(R.string.pref_latest_count_description),
	) {
		items(LATEST_COUNTS) { option ->
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_latest_count_value, option)) },
				trailingContent = { RadioButton(checked = count == option) },
				onClick = {
					count = option
					router.back()
				},
				modifier = Modifier.focusKey("latest_count_$option", initialFocus = count == option),
			)
		}
	}
}

/** How many titles the "Recently added" row [key] shows: as many as all of them or a number of its own. */
@Composable
fun SettingsHomeRowCountScreen(key: String) {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	val general by rememberPreference(userPreferences, UserPreferences.latestCount)
	var stored by rememberPreference(userPreferences, UserPreferences.homeRowLooks)
	val row = rememberHomeRowEntries().firstOrNull { it.key == key } ?: return
	val looks = HomeRowLooks.parse(stored)
	val look = looks[key] ?: HomeRowLook()

	SettingsColumn(
		title = stringResource(R.string.pref_latest_count),
		overline = row.title,
	) {
		items(listOf(null) + LATEST_COUNTS) { option ->
			ListButton(
				headingContent = { Text(latestCountLabel(option, general)) },
				trailingContent = { RadioButton(checked = look.count == option) },
				onClick = {
					stored = HomeRowLooks.serialize(looks + (key to look.copy(count = option)))
					router.back()
				},
				modifier = Modifier.focusKey("latest_count_$option", initialFocus = look.count == option),
			)
		}
	}
}

/** The number of a row; without one of its own ([count] null) the [general] one. */
@Composable
fun latestCountLabel(count: Int?, general: Int): String =
	if (count == null) stringResource(R.string.pref_latest_count_general, general)
	else stringResource(R.string.pref_latest_count_value, count)

/** Whether the "Recently added" rows keep what was watched. The server stores it for the user. */
@Composable
fun LatestWatchedSwitch() {
	val context = LocalContext.current
	val repository = koinInject<UserConfigurationRepository>()
	val user by koinInject<UserRepository>().currentUser.collectAsState()
	// What was just chosen, until the server has it
	var pending by remember { mutableStateOf<Boolean?>(null) }
	val shown = pending ?: user.latestWatched

	ListButton(
		headingContent = { Text(stringResource(R.string.pref_latest_watched)) },
		captionContent = { Text(stringResource(R.string.pref_latest_watched_description)) },
		trailingContent = { Checkbox(checked = shown) },
		onClick = {
			if (pending == null) {
				pending = !shown
				// The settings may be closed before the server answers, that it failed is still told
				ProcessLifecycleOwner.get().lifecycleScope.launch {
					try {
						repository.setLatestWatched(!shown)
					} catch (error: CancellationException) {
						throw error
					} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
						Timber.w(error, "Unable to change what the latest rows show")
						Toast.makeText(context.applicationContext, R.string.pref_latest_watched_failed, Toast.LENGTH_LONG).show()
					} finally {
						pending = null
					}
				}
			}
		},
		modifier = Modifier.focusKey("latest_watched"),
	)
}
