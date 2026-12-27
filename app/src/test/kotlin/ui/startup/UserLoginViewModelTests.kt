package org.jellyfin.androidtv.ui.startup

import androidx.lifecycle.viewModelScope
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.jellyfin.androidtv.auth.model.AuthenticatedState
import org.jellyfin.androidtv.auth.model.LoginState
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.androidtv.auth.model.UnavailableQuickConnectState
import org.jellyfin.androidtv.auth.repository.AuthenticationRepository
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.JellyfinOptions
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.Response
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.exception.TimeoutException
import org.jellyfin.sdk.api.operations.QuickConnectApi
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.QuickConnectResult
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class UserLoginViewModelTests : FunSpec({
	val server = Server(UUID.randomUUID(), "Demo", "http://demo.test")

	beforeTest { Dispatchers.setMain(Dispatchers.Unconfined) }
	afterTest { Dispatchers.resetMain() }

	fun result(code: String, authenticated: Boolean = false) = mockk<QuickConnectResult> {
		every { this@mockk.code } returns code
		every { secret } returns "secret-$code"
		every { this@mockk.authenticated } returns authenticated
	}

	fun model(quickConnect: QuickConnectApi, authentication: AuthenticationRepository): UserLoginViewModel {
		val api = mockk<ApiClient>(relaxed = true) { every { getOrCreateApi(QuickConnectApi::class, any()) } returns quickConnect }
		val jellyfin = spyk(Jellyfin(mockk<JellyfinOptions>(relaxed = true))) {
			every { createApi(any(), any(), any(), any(), any()) } returns api
		}
		val servers = mockk<ServerRepository> { every { storedServers } returns MutableStateFlow(listOf(server)) }
		return UserLoginViewModel(jellyfin, servers, authentication, DeviceInfo("id", "name"), pollInterval = 5.milliseconds)
	}

	test("a password sign in ends with the screen") {
		runBlocking {
			val answer = CompletableDeferred<LoginState>()
			var signedIn = false
			val model = model(
				mockk { coEvery { initiateQuickConnect() } throws TimeoutException() },
				mockk {
					every { authenticate(any(), any()) } returns flow {
						val state = answer.await()
						signedIn = true
						emit(state)
					}
				},
			)
			model.start(server.id)
			model.login("a", "b")
			model.cancel()
			answer.complete(AuthenticatedState)
			delay(20.milliseconds)

			signedIn shouldBe false
			model.loginState.value shouldBe null
			model.viewModelScope.cancel()
		}
	}

	test("Quick Connect goes on after the server was away, and with a new code when the old one is gone") {
		runBlocking {
			var asked = 0
			val quickConnect = mockk<QuickConnectApi> {
				coEvery { initiateQuickConnect() } returnsMany listOf("1", "2").map { Response(result(it), 200, emptyMap()) }
				coEvery { getQuickConnectState(any()) } answers {
					when (++asked) {
						1 -> throw TimeoutException()
						2 -> throw InvalidStatusException(503)
						3 -> throw InvalidStatusException(404)
						4 -> Response(result("2"), 200, emptyMap())
						else -> Response(result("2", authenticated = true), 200, emptyMap())
					}
				}
			}
			val model = model(quickConnect, mockk { every { authenticate(any(), any()) } returns flow { emit(AuthenticatedState) } })
			model.start(server.id)
			withTimeout(5.seconds) { model.loginState.first { it == AuthenticatedState } }
			asked shouldBe 5
			coVerify(exactly = 2) { quickConnect.initiateQuickConnect() }
			// The state with the new code is only there for a moment, the questions for it stay
			coVerify(exactly = 2) { quickConnect.getQuickConnectState("secret-2") }
			model.viewModelScope.cancel()
		}
	}

	test("a server without Quick Connect says so") {
		runBlocking {
			val model = model(mockk { coEvery { initiateQuickConnect() } throws InvalidStatusException(401) }, mockk())
			model.start(server.id)
			withTimeout(5.seconds) { model.quickConnectState.first { it == UnavailableQuickConnectState } }
				.shouldBeInstanceOf<UnavailableQuickConnectState>()
			model.viewModelScope.cancel()
		}
	}
})
