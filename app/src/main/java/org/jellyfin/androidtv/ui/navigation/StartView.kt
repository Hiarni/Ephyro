package org.jellyfin.androidtv.ui.navigation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.sdk.model.api.BaseItemDto
import timber.log.Timber
import kotlin.time.Duration.Companion.seconds

/** The screen the app opens with: the home screen, the favorites or a library, as the user set it. */
class StartView(
	private val userPreferences: UserPreferences,
	private val userViewsRepository: UserViewsRepository,
	private val openLibrary: suspend (BaseItemDto) -> Destination.Fragment,
) {
	/** Null for the home screen, also when the library is gone, belongs to another user or does not answer in time. */
	suspend fun destination(): Destination.Fragment? = when (val key = userPreferences[UserPreferences.startView]) {
		HOME -> null
		FAVORITES -> Destinations.favorites
		else -> try {
			withTimeoutOrNull(TIMEOUT) {
				userViewsRepository.views.first().firstOrNull { it.id.toString() == key }?.let { openLibrary(it) }
			}
		} catch (error: CancellationException) {
			throw error
		} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
			Timber.w(error, "Unable to open the start library")
			null
		}
	}

	companion object {
		const val HOME = "home"
		const val FAVORITES = "favorites"
		private val TIMEOUT = 5.seconds
	}
}
