package org.jellyfin.androidtv.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.model.api.UserDto
import java.time.Instant

/** "Recently added" keeps what the user watched; the server leaves it out unless it is told otherwise. */
val UserDto?.latestWatched get() = this?.configuration?.hidePlayedInLatest == false

/** Settings the server keeps for the user, for all apps. */
class UserConfigurationRepository(
	private val api: ApiClient,
	private val userRepository: UserRepository,
	private val dataRefreshService: DataRefreshService,
) {
	/** Whether "Recently added" keeps what was watched. Fails when the server does not take it. */
	// Leaving the settings must not end it halfway, the app would not know what the server has
	suspend fun setLatestWatched(shown: Boolean) = withContext(NonCancellable) {
		val user = withContext(Dispatchers.IO) {
			// The server only takes all settings together: based on its own, another app may have changed some since the start
			val user = api.userApi.getCurrentUser().content
			val configuration = checkNotNull(user.configuration) { "The server sent no settings of the user" }
				.copy(hidePlayedInLatest = !shown)
			api.userApi.updateUserConfiguration(user.id, configuration)
			user.copy(configuration = configuration)
		}

		// First of the two: whoever follows the user looks at once whether the rows are outdated
		dataRefreshService.lastLibraryChange = Instant.now()
		if (userRepository.currentUser.value?.id == user.id) userRepository.setCurrentUser(user)
	}
}
