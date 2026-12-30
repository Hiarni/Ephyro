package org.jellyfin.androidtv.auth

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellyfin.androidtv.auth.model.AuthenticationStoreServer
import org.jellyfin.androidtv.auth.model.AuthenticationStoreUser
import org.jellyfin.androidtv.auth.model.PrivateUser
import org.jellyfin.androidtv.auth.model.RevokedAccess
import org.jellyfin.androidtv.auth.repository.AuthenticationRepositoryImpl
import org.jellyfin.androidtv.auth.repository.Session
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import org.jellyfin.androidtv.preference.TelemetryPreferences
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.JellyfinOptions
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.exception.TimeoutException
import org.jellyfin.sdk.api.operations.SessionApi
import org.jellyfin.sdk.model.DeviceInfo
import java.util.UUID

class LogoutTests : FunSpec({
	val serverId = UUID.randomUUID()
	val user = PrivateUser(UUID.randomUUID(), serverId, "Mara", accessToken = "geheim", imageTag = null, lastUsed = 0)

	class Setup(session: Session?) {
		var stored = AuthenticationStoreUser(name = "Mara", accessToken = "geheim")
		val revoked = mutableListOf<RevokedAccess>()
		val reported = CompletableDeferred<Unit>()
		val store = mockk<AuthenticationStore> {
			every { getUser(serverId, user.id) } answers { stored }
			every { getServer(serverId) } answers { AuthenticationStoreServer(name = "Demo", address = "http://demo.test", users = mapOf(user.id to stored)) }
			every { putUser(serverId, user.id, any()) } answers { stored = thirdArg(); true }
			every { getServers() } answers { mapOf(serverId to AuthenticationStoreServer(name = "Demo", address = "http://demo.test", users = mapOf(user.id to stored))) }
			every { getRevoked() } answers { revoked.toList() }
			every { addRevoked(any()) } answers { revoked.add(firstArg()) }
			every { removeRevoked(any()) } answers { revoked.remove(firstArg()) }
		}
		val current = MutableStateFlow(session)
		val sessions = mockk<SessionApi> { coEvery { reportSessionEnded() } throws TimeoutException() }
		val telemetry = mockk<TelemetryPreferences>(relaxed = true) { every { get(TelemetryPreferences.crashReportToken) } returns "geheim" }
		val jellyfin = spyk(Jellyfin(mockk<JellyfinOptions>(relaxed = true))) {
			every { createApi(any(), any(), any(), any(), any()) } returns
				mockk<ApiClient> { every { getOrCreateApi(SessionApi::class, any()) } returns sessions }
		}
		val repository = AuthenticationRepositoryImpl(
			jellyfin,
			mockk<SessionRepository> { every { currentSession } returns current },
			store,
			mockk(),
			mockk(),
			DeviceInfo("id", "name"),
			telemetry,
			CoroutineScope(Dispatchers.Unconfined),
			awaitReports = { reported.await() },
		)
	}

	test("signing out ends the session on the server too, also when that does not answer") {
		Setup(session = null).apply {
			repository.logout(user) shouldBe true
			stored.accessToken shouldBe null
			coVerify(exactly = 1) { sessions.reportSessionEnded() }
			verify { telemetry[TelemetryPreferences.crashReportToken] = "" }
		}
	}

	test("who is signed in right now can go on until they leave") {
		Setup(Session(user.id, serverId, "geheim")).apply {
			repository.logout(user) shouldBe true
			stored.accessToken shouldBe null
			coVerify(exactly = 0) { sessions.reportSessionEnded() }

			current.value = null
			// The stop of the last title goes first
			coVerify(exactly = 0) { sessions.reportSessionEnded() }
			reported.complete(Unit)
			coVerify(exactly = 1) { sessions.reportSessionEnded() }
			current.value = Session(UUID.randomUUID(), serverId, "other")
			coVerify(exactly = 1) { sessions.reportSessionEnded() }
		}
	}

	test("removing a server ends the sessions of its accounts") {
		Setup(session = null).apply {
			repository.logoutAll(serverId)
			stored.accessToken shouldBe null
			coVerify(exactly = 1) { sessions.reportSessionEnded() }
			repository.logoutAll(serverId)
			coVerify(exactly = 1) { sessions.reportSessionEnded() }
		}
	}

	test("a server that was not told is told at the next start, one that refuses is not asked again") {
		Setup(session = null).apply {
			repository.logout(user)
			// No answer
			revoked.map { it.accessToken } shouldBe listOf("geheim")
			repository.endRevoked()
			coVerify(exactly = 2) { sessions.reportSessionEnded() }
			revoked.size shouldBe 1

			coEvery { sessions.reportSessionEnded() } throws InvalidStatusException(401)
			repository.endRevoked()
			revoked.size shouldBe 0
			repository.endRevoked()
			coVerify(exactly = 3) { sessions.reportSessionEnded() }
		}
	}

	test("an access somebody is signed in with again is not ended") {
		Setup(session = null).apply {
			val revokedAt = System.currentTimeMillis()
			stored = stored.copy(lastUsed = revokedAt + 1)
			revoked += RevokedAccess("http://demo.test", user.id, "geheim", revokedAt)
			repository.endRevoked()
			coVerify(exactly = 0) { sessions.reportSessionEnded() }
			revoked.size shouldBe 0
		}
	}

	test("signing out goes on after the app ended in the middle of it") {
		Setup(session = null).apply {
			val revokedAt = System.currentTimeMillis()
			stored = stored.copy(lastUsed = revokedAt - 1)
			revoked += RevokedAccess("http://demo.test", user.id, "geheim", revokedAt)
			repository.endRevoked()
			coVerify(exactly = 1) { sessions.reportSessionEnded() }
		}
	}

	test("a server that is gone for good is forgotten after a month") {
		Setup(session = null).apply {
			revoked += RevokedAccess("http://demo.test", user.id, "alt", revokedAt = 0)
			repository.endRevoked()
			coVerify(exactly = 1) { sessions.reportSessionEnded() }
			revoked.size shouldBe 0
		}
	}
})
