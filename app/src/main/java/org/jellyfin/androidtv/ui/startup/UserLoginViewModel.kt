package org.jellyfin.androidtv.ui.startup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.auth.model.AuthenticateMethod
import org.jellyfin.androidtv.auth.model.AuthenticatedState
import org.jellyfin.androidtv.auth.model.AuthenticatingState
import org.jellyfin.androidtv.auth.model.ConnectedQuickConnectState
import org.jellyfin.androidtv.auth.model.CredentialAuthenticateMethod
import org.jellyfin.androidtv.auth.model.LoginState
import org.jellyfin.androidtv.auth.model.PendingQuickConnectState
import org.jellyfin.androidtv.auth.model.QuickConnectAuthenticateMethod
import org.jellyfin.androidtv.auth.model.QuickConnectState
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.androidtv.auth.model.UnavailableQuickConnectState
import org.jellyfin.androidtv.auth.model.UnknownQuickConnectState
import org.jellyfin.androidtv.auth.repository.AuthenticationRepository
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.util.sdk.forUser
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.quickConnectApi
import org.jellyfin.sdk.model.DeviceInfo
import timber.log.Timber
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class UserLoginViewModel(
	jellyfin: Jellyfin,
	private val serverRepository: ServerRepository,
	private val authenticationRepository: AuthenticationRepository,
	private val defaultDeviceInfo: DeviceInfo,
	private val pollInterval: Duration = 5.seconds,
) : ViewModel() {
	private val _loginState = MutableStateFlow<LoginState?>(null)
	val loginState = _loginState.asStateFlow()

	private val _server = MutableStateFlow<Server?>(null)
	val server = _server.asStateFlow()

	private val quickConnectApi = jellyfin.createApi()
	private var quickConnectJob: Job? = null
	private var authenticationJob: Job? = null
	private val _quickConnectState = MutableStateFlow<QuickConnectState>(UnknownQuickConnectState)
	val quickConnectState = _quickConnectState.asStateFlow()

	/** Starts signing in to the server and asks it for a Quick Connect code. */
	fun start(serverId: UUID) {
		cancel()
		val server = serverRepository.storedServers.value.firstOrNull { it.id == serverId }
		_server.value = server
		if (server != null) quickConnectJob = viewModelScope.launch { quickConnect(server) }
	}

	/** The login screen is left: a code confirmed or an answer that comes from now on signs nobody in. */
	fun cancel() {
		quickConnectJob?.cancel()
		quickConnectJob = null
		authenticationJob?.cancel()
		authenticationJob = null
		_loginState.value = null
		_quickConnectState.value = UnknownQuickConnectState
	}

	fun login(username: String, password: String) {
		val server = server.value ?: return
		_loginState.value = AuthenticatingState
		authenticate(server, CredentialAuthenticateMethod(username, password))
	}

	/** Forgets why the last attempt failed, it has nothing to do with the other way to sign in. */
	fun clearError() {
		if (_loginState.value != AuthenticatingState) _loginState.value = null
	}

	/** One at a time: the last way to sign in the user chose counts. */
	private fun authenticate(server: Server, method: AuthenticateMethod): Job {
		authenticationJob?.cancel()
		return authenticationRepository.authenticate(server, method)
			.onEach { _loginState.value = it }
			.launchIn(viewModelScope)
			.also { authenticationJob = it }
	}

	/**
	 * Shows a code and asks the server every few seconds whether it was confirmed, until the user is signed in or Quick Connect
	 * is gone. A code the server does not know anymore, or that was of no use, is followed by a new one.
	 */
	private suspend fun quickConnect(server: Server) {
		try {
			quickConnectApi.update(
				baseUrl = server.address,
				deviceInfo = defaultDeviceInfo.forUser(UUID.randomUUID()),
			)

			while (_loginState.value != AuthenticatedState) {
				val code = withContext(Dispatchers.IO) { quickConnectApi.quickConnectApi.initiateQuickConnect().content }
				_quickConnectState.value = PendingQuickConnectState(code.code)
				if (!awaitConfirmation(code.secret)) continue

				_quickConnectState.value = ConnectedQuickConnectState
				authenticate(server, QuickConnectAuthenticateMethod(code.secret)).join()
			}
		} catch (err: ApiClientException) {
			Timber.e(err, "Quick Connect is not available")
			_quickConnectState.value = UnavailableQuickConnectState
		}
	}

	/** False when the server does not know the code anymore. While it does not answer the code stays, it may be back soon. */
	private suspend fun awaitConfirmation(secret: String): Boolean {
		while (true) {
			delay(pollInterval)
			try {
				val state = withContext(Dispatchers.IO) { quickConnectApi.quickConnectApi.getQuickConnectState(secret = secret).content }
				if (state.authenticated) return true
			} catch (err: InvalidStatusException) {
				Timber.w(err, "The Quick Connect code is not valid anymore")
				return false
			} catch (err: ApiClientException) {
				Timber.w(err, "Unable to ask for the Quick Connect code, trying again")
			}
		}
	}
}
