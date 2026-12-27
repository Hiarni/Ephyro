package org.jellyfin.androidtv.integration

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.auth.model.AuthenticationStoreServer
import org.jellyfin.androidtv.auth.model.AuthenticationStoreUser
import org.jellyfin.androidtv.auth.repository.Session
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import org.jellyfin.androidtv.integration.provider.ImageProvider
import org.jellyfin.sdk.api.client.ApiClient
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

class AccountAccessTests : FunSpec({
	val account = Account(UUID.randomUUID(), UUID.randomUUID())

	fun store(token: String?) = mockk<AuthenticationStore> {
		every { getServers() } returns mapOf(
			account.serverId to AuthenticationStoreServer(
				name = "Demo",
				address = "http://demo.test",
				users = mapOf(account.userId to AuthenticationStoreUser(name = "A", accessToken = token)),
			),
		)
	}

	test("the session is waited for when the system starts the process") {
		runTest {
			var token: String? = null
			val api = mockk<ApiClient> {
				every { baseUrl } answers { token?.let { "http://demo.test" } }
				every { accessToken } answers { token }
			}
			val session = MutableStateFlow<Session?>(null)
			val sessions = mockk<SessionRepository> { every { currentSession } returns session }
			launch {
				delay(3.seconds)
				token = "token"
				session.value = Session(account.userId, account.serverId, "token")
			}
			store("token").awaitAccess(api, sessions, 4.seconds) shouldBe account
		}
	}

	test("an account that signed out gives no access, although the client still has it") {
		runTest {
			val api = mockk<ApiClient> {
				every { baseUrl } returns "http://demo.test"
				every { accessToken } returns "token"
			}
			store(null).awaitAccess(api, mockk(), 4.seconds) shouldBe null
		}
	}

	test("pictures come only from the servers in use and the app itself") {
		val servers = listOf("http://demo.test:8096/jellyfin")
		fun own(source: String) = ImageProvider.isOwnImage(source, "dev.hiarni.ephyro", servers)
		own("http://demo.test:8096/jellyfin/Items/1/Images/Primary?tag=a") shouldBe true
		own("android.resource://dev.hiarni.ephyro/drawable/tile_land_tv") shouldBe true
		own("http://demo.test:8096.evil.test/x") shouldBe false
		own("http://other.test/x") shouldBe false
		own("android.resource://com.other/drawable/x") shouldBe false
	}
})
