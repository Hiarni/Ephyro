package org.jellyfin.androidtv.ui.settings.screen

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import coil3.ImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.SystemPreferences
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.util.isTvDevice
import org.koin.compose.koinInject

@Composable
fun SettingsDeveloperScreen() {
	val userPreferences = koinInject<UserPreferences>()
	val systemPreferences = koinInject<SystemPreferences>()
	val context = LocalContext.current
	val isTvDevice = remember(context) { context.isTvDevice() }

	SettingsColumn(
		title = stringResource(R.string.pref_developer_link),
		overline = stringResource(R.string.pref_about_title),
	) {
		item {
			// Legacy debug flag
			// Not in use by much components anymore
			var debuggingEnabled by rememberPreference(userPreferences, UserPreferences.debuggingEnabled)
			ListButton(
				headingContent = { Text(stringResource(R.string.lbl_enable_debug)) },
				trailingContent = { Checkbox(checked = debuggingEnabled) },
				captionContent = { Text(stringResource(R.string.desc_debug)) },
				onClick = { debuggingEnabled = !debuggingEnabled },
				modifier = Modifier.focusKey("debugging_enabled")
			)
		}

		item {
			var fmp4TranscodingEnabled by rememberPreference(userPreferences, UserPreferences.fmp4TranscodingEnabled)
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_fmp4_transcoding)) },
				trailingContent = { Checkbox(checked = fmp4TranscodingEnabled) },
				captionContent = { Text(stringResource(R.string.pref_fmp4_transcoding_description)) },
				onClick = { fmp4TranscodingEnabled = !fmp4TranscodingEnabled },
				modifier = Modifier.focusKey("fmp4_transcoding_enabled")
			)
		}

		// UI Mode toggle
		if (!isTvDevice) item {
			var disableUiModeWarning by rememberPreference(systemPreferences, SystemPreferences.disableUiModeWarning)
			ListButton(
				headingContent = { Text(stringResource(R.string.disable_ui_mode_warning)) },
				trailingContent = { Checkbox(checked = disableUiModeWarning) },
				onClick = { disableUiModeWarning = !disableUiModeWarning },
				modifier = Modifier.focusKey("disable_ui_mode_warning")
			)
		}

		item {
			// Image cache
			val imageLoader = koinInject<ImageLoader>()
			val scope = rememberCoroutineScope()
			var imageCacheSize by remember { mutableLongStateOf(0L) }
			// Thousands of files
			suspend fun readCache(clear: Boolean) {
				imageCacheSize = withContext(Dispatchers.IO) {
					if (clear) imageLoader.diskCache?.clear()
					imageLoader.diskCache?.size ?: 0L
				}
			}
			LaunchedEffect(imageLoader) { readCache(clear = false) }
			ListButton(
				headingContent = { Text(stringResource(R.string.clear_image_cache)) },
				captionContent = {
					Text(
						stringResource(
							R.string.clear_image_cache_content,
							Formatter.formatFileSize(context, imageCacheSize)
						)
					)
				},
				onClick = {
					imageLoader.memoryCache?.clear()
					scope.launch { readCache(clear = true) }
				},
				modifier = Modifier.focusKey("clear_image_cache")
			)
		}
	}
}
