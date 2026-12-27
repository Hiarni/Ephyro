package org.jellyfin.androidtv.integration

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import org.jellyfin.androidtv.util.sdk.isUsable
import org.jellyfin.sdk.api.client.ApiClient
import java.util.UUID
import kotlin.time.Duration

data class Account(val serverId: UUID, val userId: UUID)

/**
 * The account [api] may be used for outside of the app, on the home screen and in the search of the system. The client keeps its
 * access after the session ended, so this works while the app is closed, but not for an account that signed out. The session is
 * waited for up to [timeout]: when the system starts the process it is not restored yet.
 */
suspend fun AuthenticationStore.awaitAccess(api: ApiClient, sessions: SessionRepository, timeout: Duration): Account? {
	if (!api.isUsable) withTimeoutOrNull(timeout) { sessions.currentSession.first { it != null } }
	val token = api.accessToken?.takeIf { api.isUsable } ?: return null

	return getServers().firstNotNullOfOrNull { (serverId, server) ->
		server.users.entries.firstOrNull { (_, user) -> user.accessToken == token }?.let { (userId) -> Account(serverId, userId) }
	}
}
