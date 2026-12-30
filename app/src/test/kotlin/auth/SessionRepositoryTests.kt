package org.jellyfin.androidtv.auth

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verifyOrder
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.auth.model.AuthenticationStoreServer
import org.jellyfin.androidtv.auth.model.AuthenticationStoreUser
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.SessionRepositoryImpl
import org.jellyfin.androidtv.auth.repository.SessionRepositoryState
import org.jellyfin.androidtv.auth.repository.UserRepositoryImpl
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.exception.TimeoutException
import org.jellyfin.sdk.api.operations.UserApi
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.androidtv.auth.store.AuthenticationPreferences
import org.jellyfin.androidtv.preference.constant.UserSelectBehavior
import org.jellyfin.sdk.api.client.Response
import org.jellyfin.sdk.api.operations.ClientLogApi
import org.jellyfin.sdk.model.api.UserDto
import java.util.UUID

class SessionRepositoryTests : FunSpec({
	val serverId = UUID.randomUUID()
	val userId = UUID.randomUUID()

	class Setup(pin: String? = null, behavior: UserSelectBehavior = UserSelectBehavior.LAST_USER) {
		val servers = mockk<ServerRepository>(relaxed = true) {
			coEvery { getServer(serverId, any()) } returns Server(serverId, "Demo", "http://demo.test", version = "12.4.0")
		}
		val users = UserRepositoryImpl()
		val userApi = mockk<UserApi>()
		val api = mockk<ApiClient>(relaxed = true) {
			every { getOrCreateApi(UserApi::class, any()) } returns userApi
			every { getOrCreateApi(ClientLogApi::class, any()) } returns mockk(relaxed = true)
		}
		val store = mockk<AuthenticationStore>(relaxed = true) {
			every { getServer(serverId) } returns AuthenticationStoreServer(name = "Demo", address = "http://demo.test")
			every { getUser(serverId, userId) } returns AuthenticationStoreUser(name = "A", accessToken = "token", pin = pin)
		}
		val sessions = SessionRepositoryImpl(
			authenticationPreferences = mockk(relaxed = true) {
				every { this@mockk[AuthenticationPreferences.alwaysAuthenticate] } returns false
				every { this@mockk[AuthenticationPreferences.autoLoginUserBehavior] } returns behavior
				every { this@mockk[AuthenticationPreferences.lastServerId] } returns serverId.toString()
				every { this@mockk[AuthenticationPreferences.lastUserId] } returns userId.toString()
			},
			authenticationStore = store,
			userApiClient = api,
			preferencesRepository = mockk(relaxed = true),
			defaultDeviceInfo = DeviceInfo("id", "name"),
			userRepository = users,
			serverRepository = servers,
			telemetryPreferences = mockk(relaxed = true),
			onSessionChanged = {},
		)
	}

	test("a sign in left before the server answered does not leave the app waiting") {
		runTest {
			val setup = Setup()
			coEvery { setup.servers.getServer(serverId, any()) } coAnswers { awaitCancellation() }
			val job = launch(start = CoroutineStart.UNDISPATCHED) { setup.sessions.switchCurrentSession(serverId, userId) }
			setup.sessions.state.value shouldBe SessionRepositoryState.SWITCHING_SESSION
			job.cancelAndJoin()

			setup.sessions.state.value shouldBe SessionRepositoryState.READY
			setup.sessions.currentSession.value.shouldBeNull()
			setup.users.currentUser.value.shouldBeNull()
		}
	}

	test("a sign in left while the user is asked for leaves no access behind") {
		runTest {
			val setup = Setup()
			coEvery { setup.userApi.getCurrentUser() } coAnswers { awaitCancellation() }
			val job = launch(start = CoroutineStart.UNDISPATCHED) { setup.sessions.switchCurrentSession(serverId, userId) }
			coVerify(timeout = 5_000) { setup.userApi.getCurrentUser() }
			job.cancelAndJoin()

			verifyOrder {
				setup.api.update(baseUrl = "http://demo.test", accessToken = "token", clientInfo = any(), deviceInfo = any())
				setup.api.update(baseUrl = null, accessToken = null, clientInfo = any(), deviceInfo = any())
			}
		}
	}

	test("a server that does not answer is no refused account") {
		runTest {
			val setup = Setup()
			coEvery { setup.userApi.getCurrentUser() } throws TimeoutException()
			shouldThrow<TimeoutException> { setup.sessions.switchCurrentSession(serverId, userId) }
			setup.sessions.state.value shouldBe SessionRepositoryState.READY

			// Still starting, or behind a proxy that can not reach it
			coEvery { setup.userApi.getCurrentUser() } throws InvalidStatusException(503)
			shouldThrow<InvalidStatusException> { setup.sessions.switchCurrentSession(serverId, userId) }
			setup.sessions.state.value shouldBe SessionRepositoryState.READY

			coEvery { setup.userApi.getCurrentUser() } throws InvalidStatusException(401)
			setup.sessions.switchCurrentSession(serverId, userId) shouldBe false
			setup.sessions.currentSession.value.shouldBeNull()
		}
	}

	test("whoever has a PIN is not signed in by the start of the app, it is asked for") {
		runTest {
			val setup = Setup(pin = "salt:hash")
			setup.sessions.restoreSession(destroyOnly = false)
			setup.sessions.currentSession.value.shouldBeNull()
			setup.sessions.lockedAccount.value?.userId shouldBe userId
			coVerify(exactly = 0) { setup.userApi.getCurrentUser() }

			setup.sessions.forgetLockedAccount()
			setup.sessions.lockedAccount.value.shouldBeNull()
		}
	}

	test("leaving the app locks only an account with a PIN, switching the user asks nobody") {
		for (pin in listOf(null, "salt:hash")) runTest {
			val setup = Setup(pin)
			coEvery { setup.userApi.getCurrentUser() } returns Response(UserDto(id = userId, name = "A", hasPassword = true, hasConfiguredPassword = true, hasConfiguredEasyPassword = false), 200, emptyMap())
			setup.sessions.switchCurrentSession(serverId, userId) shouldBe true
			setup.sessions.lockedAccount.value.shouldBeNull()

			setup.sessions.restoreSession(destroyOnly = true)
			setup.sessions.currentSession.value?.userId shouldBe userId.takeIf { pin == null }
			setup.sessions.lockedAccount.value?.userId shouldBe userId.takeIf { pin != null }

			setup.sessions.destroyCurrentSession()
			setup.sessions.lockedAccount.value.shouldBeNull()
		}
	}

	test("an account signed out in the settings is gone once the app is left") {
		runTest {
			val setup = Setup()
			coEvery { setup.userApi.getCurrentUser() } returns Response(UserDto(id = userId, name = "A", hasPassword = true, hasConfiguredPassword = true, hasConfiguredEasyPassword = false), 200, emptyMap())
			setup.sessions.switchCurrentSession(serverId, userId) shouldBe true
			every { setup.store.getUser(serverId, userId) } returns AuthenticationStoreUser(name = "A", accessToken = null)
			setup.sessions.restoreSession(destroyOnly = true)
			setup.sessions.currentSession.value.shouldBeNull()
		}
	}

	test("an access taken back on the server ends the session, no answer does not") {
		runTest {
			val setup = Setup()
			coEvery { setup.userApi.getCurrentUser() } returns Response(UserDto(id = userId, name = "A", hasPassword = true, hasConfiguredPassword = true, hasConfiguredEasyPassword = false), 200, emptyMap())
			setup.sessions.endIfRevoked() shouldBe false
			setup.sessions.switchCurrentSession(serverId, userId) shouldBe true
			setup.sessions.endIfRevoked() shouldBe false
			for (error in listOf(TimeoutException(), InvalidStatusException(503), InvalidStatusException(403))) {
				coEvery { setup.userApi.getCurrentUser() } throws error
				setup.sessions.endIfRevoked() shouldBe false
			}
			setup.sessions.currentSession.value?.userId shouldBe userId
			coEvery { setup.userApi.getCurrentUser() } throws InvalidStatusException(401)
			setup.sessions.endIfRevoked() shouldBe true
			setup.sessions.currentSession.value.shouldBeNull()
		}
	}
})
