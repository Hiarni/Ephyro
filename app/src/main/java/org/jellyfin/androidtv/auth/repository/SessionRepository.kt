package org.jellyfin.androidtv.auth.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.androidtv.auth.store.AuthenticationPreferences
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.androidtv.preference.TelemetryPreferences
import org.jellyfin.androidtv.preference.constant.UserSelectBehavior.DISABLED
import org.jellyfin.androidtv.preference.constant.UserSelectBehavior.LAST_USER
import org.jellyfin.androidtv.preference.constant.UserSelectBehavior.SPECIFIC_USER
import org.jellyfin.androidtv.util.apiclient.isRefusal
import org.jellyfin.androidtv.util.apiclient.primaryImage
import org.jellyfin.androidtv.util.sdk.forUser
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.clientLogApi
import org.jellyfin.sdk.api.client.extensions.userApi
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.UserDto
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import timber.log.Timber
import java.net.HttpURLConnection.HTTP_UNAUTHORIZED
import java.util.UUID

data class Session(
	val userId: UUID,
	val serverId: UUID,
	val accessToken: String,
)

/** Names the server and user for lists kept on disk (ItemListStore). */
val Session.listOwner: String get() = listOwner(serverId, userId)

fun listOwner(server: UUID, user: UUID) = "$server|$user"

enum class SessionRepositoryState {
	READY,
	RESTORING_SESSION,
	SWITCHING_SESSION,
}

interface SessionRepository {
	val currentSession: StateFlow<Session?>
	val state: StateFlow<SessionRepositoryState>

	/** Who would be signed in, was it not for their PIN: it is asked for right away. */
	val lockedAccount: StateFlow<Session?>

	suspend fun restoreSession(destroyOnly: Boolean)
	/** False when the session can not be used. Throws an [ApiClientException] when the server does not answer. */
	suspend fun switchCurrentSession(serverId: UUID, userId: UUID): Boolean
	fun destroyCurrentSession()

	/** Ends the session when the server does not accept its access anymore; true then. Without an answer it stays. */
	suspend fun endIfRevoked(): Boolean

	/** The PIN of [lockedAccount] was not entered, somebody else may want in. */
	fun forgetLockedAccount()
}

class SessionRepositoryImpl(
	private val authenticationPreferences: AuthenticationPreferences,
	private val authenticationStore: AuthenticationStore,
	private val userApiClient: ApiClient,
	private val preferencesRepository: PreferencesRepository,
	private val defaultDeviceInfo: DeviceInfo,
	private val userRepository: UserRepository,
	private val serverRepository: ServerRepository,
	private val telemetryPreferences: TelemetryPreferences,
	/** Forgets what belongs to the user before. */
	private val onSessionChanged: () -> Unit,
) : SessionRepository {
	private val currentSessionMutex = Mutex()
	private val _currentSession = MutableStateFlow<Session?>(null)
	override val currentSession = _currentSession.asStateFlow()
	private val _state = MutableStateFlow(SessionRepositoryState.READY)
	override val state = _state.asStateFlow()
	private val _lockedAccount = MutableStateFlow<Session?>(null)
	override val lockedAccount = _lockedAccount.asStateFlow()

	override suspend fun restoreSession(destroyOnly: Boolean): Unit = withContext(NonCancellable) {
		currentSessionMutex.withLock {
			Timber.i("Restoring session")

			_state.value = SessionRepositoryState.RESTORING_SESSION

			val alwaysAuthenticate = authenticationPreferences[AuthenticationPreferences.alwaysAuthenticate]
			val autoLoginBehavior = authenticationPreferences[AuthenticationPreferences.autoLoginUserBehavior]
			val current = currentSession.value

			try {
				when {
					alwaysAuthenticate -> destroyCurrentSession()
					autoLoginBehavior == DISABLED -> destroyCurrentSession()
					// Signed out or removed in the settings: it was only good until the app is left
					destroyOnly && current != null && !current.isStored -> destroyCurrentSession()
					// The app is left: it asks again when it is opened the next time
					destroyOnly && current != null && current.hasPin -> lock(current)
					autoLoginBehavior == LAST_USER && !destroyOnly -> restore(createLastUserSession())
					autoLoginBehavior == SPECIFIC_USER && !destroyOnly -> {
						val serverId = authenticationPreferences[AuthenticationPreferences.autoLoginServerId].toUUIDOrNull()
						val userId = authenticationPreferences[AuthenticationPreferences.autoLoginUserId].toUUIDOrNull()
						if (serverId != null && userId != null) restore(createUserSession(serverId, userId))
					}
				}
			} catch (err: ApiClientException) {
				Timber.w(err, "Unable to restore the session: the server does not answer")
			}

			_state.value = SessionRepositoryState.READY
		}
	}

	private val Session.isStored get() = authenticationStore.getUser(serverId, userId)?.accessToken == accessToken
	private val Session.hasPin get() = authenticationStore.getUser(serverId, userId)?.pin != null

	private suspend fun restore(session: Session?) {
		if (session?.hasPin == true) lock(session) else setCurrentSession(session)
	}

	private fun lock(session: Session) {
		destroyCurrentSession()
		_lockedAccount.value = session
	}

	override fun forgetLockedAccount() {
		_lockedAccount.value = null
	}

	override suspend fun switchCurrentSession(serverId: UUID, userId: UUID): Boolean {
		// No change in user - don't switch
		if (currentSession.value?.userId == userId) {
			Timber.d("Current session user is the same as the requested user")
			return false
		}

		_state.value = SessionRepositoryState.SWITCHING_SESSION
		Timber.i("Switching current session to user $userId")

		try {
			val session = createUserSession(serverId, userId)
			if (session == null) {
				Timber.w("Could not switch to non-existing session for user $userId")
				return false
			}

			return setCurrentSession(session)
		} catch (err: CancellationException) {
			// The user left before the server answered: nobody is signed in, not half of a session either
			destroyCurrentSession()
			userApiClient.applySession(null)
			throw err
		} finally {
			// Whatever happens: the start screen waits for this state
			_state.value = SessionRepositoryState.READY
		}
	}

	override fun destroyCurrentSession() {
		Timber.i("Destroying current session")

		userRepository.setCurrentUser(null)
		serverRepository.setCurrentServer(null)
		_lockedAccount.value = null
		_currentSession.value = null
		_state.value = SessionRepositoryState.READY
	}

	override suspend fun endIfRevoked(): Boolean {
		val session = currentSession.value ?: return false
		try {
			withContext(Dispatchers.IO) { userApiClient.userApi.getCurrentUser() }
			return false
		} catch (err: ApiClientException) {
			if ((err as? InvalidStatusException)?.status != HTTP_UNAUTHORIZED) return false
		}
		// Somebody else may have signed in meanwhile
		if (currentSession.value !== session) return false
		Timber.w("The server does not accept the access of the current session anymore")
		destroyCurrentSession()
		return true
	}

	/** False when the session can not be used. Throws when the server does not answer. */
	private suspend fun setCurrentSession(session: Session?): Boolean {
		var server: Server? = null

		if (session != null) {
			// No change in session - don't switch
			if (currentSession.value?.userId == session.userId) return true

			// Update last active user
			authenticationPreferences[AuthenticationPreferences.lastServerId] = session.serverId.toString()
			authenticationPreferences[AuthenticationPreferences.lastUserId] = session.userId.toString()

			// Check if server version is supported
			server = serverRepository.getServer(session.serverId, true)
			if (server == null || !server.versionSupported) return false
		}

		// Update session after binding the apiclient settings
		val deviceInfo = session?.let { defaultDeviceInfo.forUser(it.userId) } ?: defaultDeviceInfo
		Timber.i("Updating current session. userId=${session?.userId} server=${server?.serverVersion}")

		val applied = userApiClient.applySession(session, deviceInfo)
		if (applied && session != null) {
			try {
				val user = withContext(Dispatchers.IO) {
					userApiClient.userApi.getCurrentUser().content
				}
				userRepository.setCurrentUser(user)
				serverRepository.setCurrentServer(server)
				updateStoredUser(session, user)
			} catch (err: ApiClientException) {
				Timber.e(err, "Unable to authenticate: bad response when getting user info")
				destroyCurrentSession()
				// Only an answer of the server says something about the account, without one it is just not there
				if (!err.isRefusal) throw err
				return false
			}

			// Update crash reporting URL
			val crashReportUrl = userApiClient.clientLogApi.logFileUrl()
			telemetryPreferences[TelemetryPreferences.crashReportUrl] = crashReportUrl
			telemetryPreferences[TelemetryPreferences.crashReportToken] = session.accessToken
		} else {
			userRepository.setCurrentUser(null)
			serverRepository.setCurrentServer(null)
		}
		preferencesRepository.onSessionChanged()
		onSessionChanged()
		_lockedAccount.value = null
		_currentSession.value = session

		return true
	}

	/** Name and picture may have changed since the last sign in, the list of users shows them without asking the server. */
	private fun updateStoredUser(session: Session, user: UserDto) {
		val stored = authenticationStore.getUser(session.serverId, session.userId) ?: return
		val updated = stored.copy(name = user.name ?: stored.name, imageTag = user.primaryImage?.tag)
		if (updated != stored) authenticationStore.putUser(session.serverId, session.userId, updated)
	}

	private fun createLastUserSession(): Session? {
		val lastUserId = authenticationPreferences[AuthenticationPreferences.lastUserId].toUUIDOrNull()
		val lastServerId = authenticationPreferences[AuthenticationPreferences.lastServerId].toUUIDOrNull()

		return if (lastUserId != null && lastServerId != null) createUserSession(lastServerId, lastUserId)
		else null
	}

	private fun createUserSession(serverId: UUID, userId: UUID): Session? {
		val account = authenticationStore.getUser(serverId, userId)
		if (account?.accessToken == null) return null

		return Session(
			userId = userId,
			serverId = serverId,
			accessToken = account.accessToken
		)
	}

	private fun ApiClient.applySession(session: Session?, newDeviceInfo: DeviceInfo = defaultDeviceInfo): Boolean {
		if (session == null) {
			update(
				baseUrl = null,
				accessToken = null,
				deviceInfo = newDeviceInfo,
			)
		} else {
			val server = authenticationStore.getServer(session.serverId)
				?: return false

			update(
				baseUrl = server.address,
				accessToken = session.accessToken,
				deviceInfo = newDeviceInfo,
			)
		}

		return true
	}
}
