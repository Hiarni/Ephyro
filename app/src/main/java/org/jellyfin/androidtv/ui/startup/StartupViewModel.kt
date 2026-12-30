package org.jellyfin.androidtv.ui.startup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.auth.model.AuthenticationSortBy
import org.jellyfin.androidtv.auth.model.AutomaticAuthenticateMethod
import org.jellyfin.androidtv.auth.model.LoginState
import org.jellyfin.androidtv.auth.model.PrivateUser
import org.jellyfin.androidtv.auth.model.PublicUser
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.androidtv.auth.model.User
import org.jellyfin.androidtv.auth.repository.AuthenticationRepository
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.ServerUserRepository
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.UserPins
import org.jellyfin.androidtv.auth.store.AuthenticationPreferences
import org.jellyfin.androidtv.preference.constant.UserSelectBehavior
import org.jellyfin.androidtv.ui.tv.rows.ROW_RETRY_DELAYS_MS
import org.jellyfin.androidtv.wake.ServerWaker
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import java.util.UUID

/** The users of a server. [users] is null as long as there are none, but the server was not asked for its public ones yet. */
data class ServerUsers(val serverId: UUID, val users: List<User>?)

class StartupViewModel(
	private val serverRepository: ServerRepository,
	private val serverUserRepository: ServerUserRepository,
	private val authenticationRepository: AuthenticationRepository,
	private val authenticationPreferences: AuthenticationPreferences,
	private val sessionRepository: SessionRepository,
	private val pins: UserPins,
	private val waker: ServerWaker,
	/** An account signed out or is gone, on the home screen of the device too. */
	private val onAccountGone: () -> Unit = {},
) : ViewModel() {
	val pages = StartupStack()

	val storedServers = serverRepository.storedServers
	val discoveredServers = serverRepository.discoveredServers

	private val _discovering = MutableStateFlow(false)

	/** Whether the network is searched for servers right now. */
	val discovering = _discovering.asStateFlow()

	private val _users = MutableStateFlow<ServerUsers?>(null)
	val users = _users.asStateFlow()

	private val _waking = MutableStateFlow<Int?>(null)

	/** For how many seconds the server is being woken, null when it is not. */
	val waking = _waking.asStateFlow()

	private var wakeJob: Deferred<Boolean>? = null
	private var usersJob: Job? = null
	private var discoveryJob: Job? = null

	private val userComparator = compareByDescending<User> { user ->
		if (
			authenticationPreferences[AuthenticationPreferences.sortBy] == AuthenticationSortBy.LAST_USE &&
			user is PrivateUser
		) user.lastUsed
		else null
	}.thenBy { user -> user.name }

	fun getServer(id: UUID) = serverRepository.storedServers.value
		.find { it.id == id }

	/** Shows the users known to this device at once and adds the public ones of the server. */
	fun loadUsers(server: Server) {
		usersJob?.cancel()
		usersJob = viewModelScope.launch {
			val storedUsers = serverUserRepository.getStoredServerUsers(server)
			val storedUserIds = storedUsers.map { it.id }
			fun with(publicUsers: List<User>) = (storedUsers + publicUsers.filterNot { it.id in storedUserIds }).sortedWith(userComparator)

			// Loading again keeps the public ones, they would be gone for a moment
			val known = users.value?.takeIf { it.serverId == server.id }?.users.orEmpty().filterIsInstance<PublicUser>()
			_users.value = ServerUsers(server.id, with(known).ifEmpty { null })
			var publicUsers = serverUserRepository.getPublicServerUsers(server)
			// Without an answer (a TV just waking up) the known ones stay, and the others follow once the server is there
			if (publicUsers == null) _users.value = ServerUsers(server.id, with(known))
			for (pause in ROW_RETRY_DELAYS_MS) {
				if (publicUsers != null) break
				delay(pause)
				publicUsers = serverUserRepository.getPublicServerUsers(server)
			}
			if (publicUsers != null) _users.value = ServerUsers(server.id, with(publicUsers))
		}
	}

	fun addServer(address: String) = serverRepository.addServer(address)

	fun deleteServer(serverId: UUID) {
		viewModelScope.launch {
			serverRepository.deleteServer(serverId)
			onAccountGone()
		}
	}

	fun authenticate(server: Server, user: User): Flow<LoginState> =
		authenticationRepository.authenticate(server, AutomaticAuthenticateMethod(user))

	/** Whether [user] has to enter their PIN first. Whoever always signs in with the password is asked for that one. */
	fun asksPin(user: User) =
		!authenticationPreferences[AuthenticationPreferences.alwaysAuthenticate] && pins.isAsked(user.serverId, user.id)

	suspend fun isPin(user: User, pin: String) = pins.matches(user.serverId, user.id, pin)

	/** The user to ask for their PIN without being chosen. */
	val lockedAccount = sessionRepository.lockedAccount

	fun forgetLockedAccount() = sessionRepository.forgetLockedAccount()

	fun getUserImage(server: Server, user: User): String? =
		authenticationRepository.getUserImageUrl(server, user)

	fun signOut(server: Server, user: User) {
		authenticationRepository.logout(user)
		onAccountGone()
		loadUsers(server)
	}

	fun removeUser(server: Server, user: PrivateUser) {
		authenticationRepository.logout(user)
		serverUserRepository.deleteStoredUser(user)
		onAccountGone()
		loadUsers(server)
	}

	fun loadDiscoveryServers() {
		// Only run one discovery process at a time
		if (discoveryJob?.isActive == true) return

		discoveryJob = viewModelScope.launch {
			_discovering.value = true
			try {
				withContext(Dispatchers.IO) { serverRepository.loadDiscoveryServers() }
			} finally {
				_discovering.value = false
			}
		}
	}

	fun reloadStoredServers() {
		viewModelScope.launch { serverRepository.loadStoredServers() }
	}

	/** Back from the settings: reads the servers and the users on show again, some may be gone. */
	fun reload() {
		onAccountGone()
		reloadStoredServers()
		(pages.current as? StartupPage.Users)?.let { getServer(it.serverId) }?.let(::loadUsers)
	}

	suspend fun getLastServer(): Server? {
		serverRepository.loadStoredServers()
		return lockedAccount.value?.let { getServer(it.serverId) }
			?: serverRepository.storedServers.value.maxByOrNull { it.dateLastAccessed }
	}

	/** Wakes the server the app starts with if it sleeps, see [awaitServer]. */
	fun wakeServer() {
		wakeJob = viewModelScope.async {
			val server = serverToWake() ?: return@async false
			try {
				waker.wake(server) { second ->
					_waking.value = second
					if (pages.current == null) pages.reset(StartupPage.Splash)
				}
			} finally {
				_waking.value = null
			}
		}
	}

	private suspend fun serverToWake(): Server? {
		val last = getLastServer()
		// Who is signed in, or only has to enter the PIN, goes on there
		sessionRepository.currentSession.value?.let { getServer(it.serverId) }?.let { return it }
		if (lockedAccount.value != null) return last
		if (authenticationPreferences[AuthenticationPreferences.autoLoginUserBehavior] != UserSelectBehavior.SPECIFIC_USER) return last
		return authenticationPreferences[AuthenticationPreferences.autoLoginServerId].toUUIDOrNull()?.let(::getServer) ?: last
	}

	/**
	 * Signs in again when the server slept the first time, true when that worked. Not for someone [switching] the user: they
	 * want to choose.
	 */
	suspend fun signInAfterWaking(switching: Boolean): Boolean {
		if (!awaitServer() || switching) return false
		sessionRepository.restoreSession(destroyOnly = false)
		return sessionRepository.currentSession.value != null
	}

	/** Waits for [wakeServer]; true when the server slept and is there now. */
	suspend fun awaitServer(): Boolean {
		val job = wakeJob ?: return false
		job.join()
		wakeJob = null
		return !job.isCancelled && job.await()
	}

	fun stopWaking() {
		wakeJob?.cancel()
	}

	/** Asks the server for its name, version and notice; what changed shows up in [storedServers]. */
	suspend fun updateServer(server: Server) {
		if (serverRepository.updateServer(server)) serverRepository.loadStoredServers()
	}
}
