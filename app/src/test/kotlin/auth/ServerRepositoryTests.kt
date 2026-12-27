package org.jellyfin.androidtv.auth

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import org.jellyfin.androidtv.auth.model.AuthenticationStoreServer
import org.jellyfin.androidtv.auth.model.AuthenticationStoreUser
import org.jellyfin.androidtv.auth.model.ConnectedState
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.androidtv.auth.model.UnableToConnectState
import org.jellyfin.androidtv.auth.repository.ServerRepositoryImpl
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.JellyfinOptions
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.Response
import org.jellyfin.sdk.api.client.exception.TimeoutException
import org.jellyfin.sdk.api.operations.BrandingApi
import org.jellyfin.sdk.api.operations.SystemApi
import org.jellyfin.sdk.discovery.RecommendedServerInfo
import org.jellyfin.sdk.discovery.RecommendedServerInfoScore
import org.jellyfin.sdk.model.api.BrandingOptionsDto
import org.jellyfin.sdk.model.api.PublicSystemInfo
import org.jellyfin.sdk.model.api.ServerDiscoveryInfo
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

	test("a server without a valid id is not added") {
		val info = PublicSystemInfo(id = null, serverName = "Demo", version = "12.4.0", startupWizardCompleted = true)
		val server = mockk<RecommendedServerInfo>(relaxed = true) {
			every { score } returns RecommendedServerInfoScore.GREAT
			every { this@mockk.address } returns address
			every { systemInfo } returns Result.success(info)
		}
		val jellyfin = spyk(Jellyfin(mockk<JellyfinOptions>(relaxed = true))) {
			coEvery { discovery.getAddressCandidates(any()) } returns listOf(address)
			coEvery { discovery.getRecommendedServers(any<Collection<String>>(), any()) } returns listOf(server)
		}
		ServerRepositoryImpl(jellyfin, mockk()).addServer(address).toList().last().shouldBeInstanceOf<UnableToConnectState>()
	}

	test("an answer in the network without a valid id is passed over") {
		fun answer(id: String) = ServerDiscoveryInfo(address = address, id = id, name = id)
		val jellyfin = spyk(Jellyfin(mockk<JellyfinOptions>(relaxed = true))) {
			every { discovery.discoverLocalServers(any(), any()) } returns flowOf(answer("abc"), answer(id.toString()))
		}
		val repository = ServerRepositoryImpl(jellyfin, mockk())
		repository.loadDiscoveryServers()
		repository.discoveredServers.value.map { it.id } shouldBe listOf(id)
	}

	test("a user who signed out during the refresh stays signed out, a removed server stays removed") {
		val user = UUID.randomUUID()
		fun server(token: String?) = AuthenticationStoreServer(
			name = "Alt", address = address, version = "12.3.0", users = mapOf(user to AuthenticationStoreUser(name = "A", accessToken = token)),
		)
		for (after in listOf(server(null), null)) {
			var stored: AuthenticationStoreServer? = server("token")
			val store = mockk<AuthenticationStore> {
				every { getServer(id) } answers { stored }
				every { putServer(id, any()) } answers { stored = secondArg(); true }
			}
			val brandingApi = mockk<BrandingApi> {
				coEvery { getBrandingOptions() } answers { Response(BrandingOptionsDto(splashscreenEnabled = true), 200, emptyMap()) }
			}
			val systemApi = mockk<SystemApi> {
				coEvery { getPublicSystemInfo() } answers {
					stored = after
					Response(PublicSystemInfo(id = id.toString(), serverName = "Neu", version = "12.4.0"), 200, emptyMap())
				}
			}
			val api = mockk<ApiClient> {
				every { getOrCreateApi(BrandingApi::class, any()) } returns brandingApi
				every { getOrCreateApi(SystemApi::class, any()) } returns systemApi
			}
			val jellyfin = spyk(Jellyfin(mockk<JellyfinOptions>(relaxed = true))) {
				every { createApi(any(), any(), any(), any(), any()) } returns api
			}
			ServerRepositoryImpl(jellyfin, store).updateServer(Server(id, "Alt", address), force = true) shouldBe (after != null)
			stored?.name shouldBe after?.let { "Neu" }
			stored?.users?.get(user)?.accessToken shouldBe null
		}
	}

	test("a new name or version makes another server, so the screens show it") {
		(Server(id, "Alt", address, version = "12.3.0") == Server(id, "Neu", address, version = "12.4.0")) shouldBe false
	}

	test("a server at another address does not get the sign ins of the one it says to be") {
		val user = UUID.randomUUID()
		fun known(address: String) = AuthenticationStoreServer(
			name = "Demo",
			address = address,
			users = mapOf(user to AuthenticationStoreUser(name = "Mara", accessToken = "geheim")),
		)
		val moved = add(known("http://192.168.0.10:8096")) { BrandingOptionsDto(splashscreenEnabled = false) }
		moved.address shouldBe address
		moved.users.getValue(user).name shouldBe "Mara"
		moved.users.getValue(user).accessToken shouldBe null

		add(known("$address/")) { BrandingOptionsDto(splashscreenEnabled = false) }.users.getValue(user).accessToken shouldBe "geheim"
	}
})
