package org.jellyfin.androidtv.auth

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.flow.toList
import org.jellyfin.androidtv.auth.model.AuthenticationStoreServer
import org.jellyfin.androidtv.auth.model.ConnectedState
import org.jellyfin.androidtv.auth.repository.ServerRepositoryImpl
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.JellyfinOptions
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.Response
import org.jellyfin.sdk.api.client.exception.TimeoutException
import org.jellyfin.sdk.api.operations.BrandingApi
import org.jellyfin.sdk.discovery.RecommendedServerInfo
import org.jellyfin.sdk.discovery.RecommendedServerInfoScore
import org.jellyfin.sdk.model.api.BrandingOptionsDto
import org.jellyfin.sdk.model.api.PublicSystemInfo
import java.util.UUID

class ServerRepositoryTests : FunSpec({
	val id = UUID.randomUUID()
	val address = "http://demo.test"

	/** What is stored after the server was added, with [branding] as its answer. */
	suspend fun add(known: AuthenticationStoreServer?, branding: () -> BrandingOptionsDto): AuthenticationStoreServer {
		val stored = mutableMapOf<UUID, AuthenticationStoreServer>()
		if (known != null) stored[id] = known
		val store = mockk<AuthenticationStore> {
			every { getServer(id) } answers { stored[id] }
			every { getServers() } answers { stored }
			every { putServer(id, any()) } answers {
				stored[id] = secondArg()
				true
			}
		}
		val brandingApi = mockk<BrandingApi> {
			coEvery { getBrandingOptions() } answers { Response(branding(), 200, emptyMap()) }
		}
		val api = mockk<ApiClient> { every { getOrCreateApi(BrandingApi::class, any()) } returns brandingApi }
		val info = PublicSystemInfo(id = id.toString(), serverName = "Demo", version = "12.4.0", startupWizardCompleted = true)
		val server = mockk<RecommendedServerInfo> {
			every { score } returns RecommendedServerInfoScore.GREAT
			every { this@mockk.address } returns address
			every { systemInfo } returns Result.success(info)
		}
		val jellyfin = spyk(Jellyfin(mockk<JellyfinOptions>(relaxed = true))) {
			coEvery { discovery.getAddressCandidates(any()) } returns listOf(address)
			coEvery { discovery.getRecommendedServers(any<Collection<String>>(), any()) } returns listOf(server)
			every { createApi(any(), any(), any(), any(), any()) } returns api
		}

		ServerRepositoryImpl(jellyfin, store).addServer(address).toList().last().shouldBeInstanceOf<ConnectedState>()
		return stored.getValue(id)
	}

	test("a server is added with its login text") {
		val server = add(known = null) { BrandingOptionsDto(loginDisclaimer = "Hallo", splashscreenEnabled = true) }
		server.name shouldBe "Demo"
		server.loginDisclaimer shouldBe "Hallo"
		server.splashscreenEnabled shouldBe true
	}

	test("a server is added without it when that request fails") {
		val server = add(known = null) { throw TimeoutException() }
		server.name shouldBe "Demo"
		server.loginDisclaimer shouldBe null
		server.splashscreenEnabled shouldBe false
	}

	test("a known server keeps its login text when that request fails") {
		val known = AuthenticationStoreServer(name = "Alt", address = address, loginDisclaimer = "Hallo", splashscreenEnabled = true)
		val server = add(known) { throw TimeoutException() }
		server.name shouldBe "Demo"
		server.loginDisclaimer shouldBe "Hallo"
		server.splashscreenEnabled shouldBe true
	}
})
