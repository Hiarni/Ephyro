package org.jellyfin.androidtv.ui.settings.screen.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.LibraryPreferences
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.preference.Preference
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.compose.koinInject
import timber.log.Timber
import java.util.UUID

/**
 * The display preferences of a library, null while loading. When they couldn't be loaded the screen shows the defaults
 * and changes stay local: the store never saves, so the settings on the server are kept.
 */
@Composable
fun rememberLibraryPreferences(displayPreferencesId: String): LibraryPreferences? {
	val preferencesRepository = koinInject<PreferencesRepository>()
	return key(preferencesRepository, displayPreferencesId) {
		val preferences by produceState<LibraryPreferences?>(null) {
			value = preferencesRepository.loadLibraryPreferences(displayPreferencesId)
		}
		preferences
	}
}

/**
 * A library preference as state. Changes are saved through [PreferencesRepository.commitLibraryPreferences]: in the
 * background, one request at a time, also when the screen is left right away.
 */
@Composable
fun <T : Any> rememberLibraryPreference(preferences: LibraryPreferences, preference: Preference<T>): MutableState<T> {
	val preferencesRepository = koinInject<PreferencesRepository>()
	val state = remember(preferences) { mutableStateOf(preferences[preference]) }
	LaunchedEffect(preferences, state.value) {
		if (preferences[preference] != state.value) {
			preferences[preference] = state.value
			preferencesRepository.commitLibraryPreferences(preferences)
		}
	}
	return state
}

@Composable
@JvmName("rememberLibraryEnumPreference")
fun <T : Enum<T>> rememberLibraryPreference(preferences: LibraryPreferences, preference: Preference<T>): MutableState<T> {
	val preferencesRepository = koinInject<PreferencesRepository>()
	val state = remember(preferences) { mutableStateOf(preferences[preference]) }
	LaunchedEffect(preferences, state.value) {
		if (preferences[preference] != state.value) {
			preferences[preference] = state.value
			preferencesRepository.commitLibraryPreferences(preferences)
		}
	}
	return state
}

@Composable
fun rememberBaseItemDto(itemId: UUID): BaseItemDto? {
	val api = koinInject<ApiClient>()
	return key(api, itemId) {
		val item by produceState<BaseItemDto?>(null) {
			value = try {
				withContext(Dispatchers.IO) {
					api.userLibraryApi.getItem(itemId = itemId).content
				}
			} catch (error: ApiClientException) {
				Timber.w(error, "Failed to get display settings item $itemId")
				null
			}
		}
		item
	}
}

/**
 * Makes the same [change] to every library with a grid and returns how many the server took. Libraries whose settings
 * couldn't be loaded are skipped, so their other settings aren't overwritten with defaults.
 */
suspend fun applyToAllLibraries(
	userViewsRepository: UserViewsRepository,
	preferencesRepository: PreferencesRepository,
	change: (LibraryPreferences) -> Unit,
): Int {
	var count = 0
	try {
		// Never waits forever without the server (the list then comes from the last start or not at all)
		val views = withTimeoutOrNull(LIBRARIES_TIMEOUT_MS) { userViewsRepository.views.first() }.orEmpty()
		for (view in views) {
			val id = view.displayPreferencesId ?: continue
			if (!userViewsRepository.allowGridView(view.collectionType)) continue
			val preferences = preferencesRepository.loadLibraryPreferencesOrNull(id) ?: continue
			change(preferences)
			if (preferencesRepository.saveLibraryPreferences(preferences)) count++
		}
	} catch (err: ApiClientException) {
		Timber.w(err, "Unable to apply a setting to all libraries")
	}
	return count
}

private const val LIBRARIES_TIMEOUT_MS = 10_000L
