package org.jellyfin.androidtv.ui.playback.external

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.serialization.json.Json
import org.jellyfin.androidtv.auth.model.AuthenticationStoreUser
import org.jellyfin.androidtv.auth.repository.Session
import org.jellyfin.androidtv.auth.store.AuthenticationStore
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID
import kotlin.time.Duration.Companion.minutes

class ExternalPlayTests : FunSpec({
	test("a player that was only left does not make the server take the film for watched") {
		ExternalPlayResult.Success(completed = false).tellsAnything shouldBe false
		ExternalPlayResult.Success(completed = false, position = 5.minutes).tellsAnything shouldBe true
		ExternalPlayResult.Success(completed = true).tellsAnything shouldBe true
		ExternalPlayResult.Success().tellsAnything shouldBe true
	}

	test("the position goes to the account that started the film, whoever is signed in now") {
		val (server, starter, other) = List(3) { UUID.randomUUID() }
		val item = ExternalPlayItem("", null, BaseItemKind.MOVIE, 5, "", server.toString(), starter.toString())
		val api = mockk<ApiClient>()
		val own = mockk<ApiClient>()
		val jellyfin = mockk<Jellyfin> {
			every { options } returns mockk(relaxed = true)
			every { createApi(baseUrl = "http://tv", accessToken = "token", clientInfo = any(), deviceInfo = any(), httpClientOptions = any()) } returns own
		}
		val accounts = mockk<AuthenticationStore> {
			every { getServer(server) } returns mockk { every { address } returns "http://tv" }
			every { getUser(server, starter) } returns AuthenticationStoreUser("starter", accessToken = "token")
		}
		fun of(session: Session?) = item.apiOfAccount(api, session, accounts, jellyfin, DeviceInfo("tv", "TV"))

		of(Session(starter, server, "token")) shouldBe api
		of(Session(other, server, "other")) shouldBe own
		of(null) shouldBe own
		every { accounts.getUser(server, starter) } returns null
		of(null) shouldBe null
	}

	test("what was started survives the end of the app") {
		val item = ExternalPlayItem(UUID.randomUUID().toString(), null, BaseItemKind.EPISODE, 5, "org.videolan.vlc/.Player")
		Json.decodeFromString<ExternalPlayItem>(Json.encodeToString(item)) shouldBe item
	}
})
