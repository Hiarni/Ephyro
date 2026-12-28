package org.jellyfin.androidtv.ui.playback.external

import android.app.Activity
import androidx.activity.result.ActivityResult
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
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
		ExternalPlayResult.Success(completed = false).tellsAnything(90.minutes, 2.hours) shouldBe false
		ExternalPlayResult.Success(completed = false, position = 5.minutes).tellsAnything(5.minutes, 2.hours) shouldBe true
		ExternalPlayResult.Success(position = 5.minutes).tellsAnything(5.seconds, 2.hours) shouldBe true
		ExternalPlayResult.Success(completed = true).tellsAnything(5.seconds, 2.hours) shouldBe true
	}

	test("VLC says the same at the end and when it was left before the first picture") {
		val vlc = VlcExternalPlayerApi().parseResult(
			ActivityResult(Activity.RESULT_OK, mockk { every { getLongExtra("extra_position", any()) } returns 0L })
		) as ExternalPlayResult.Success
		vlc.tellsAnything(5.seconds, 2.hours) shouldBe false
		vlc.tellsAnything(90.minutes, 2.hours) shouldBe true
		vlc.tellsAnything(90.minutes, null) shouldBe true
		// A home video shorter than a minute, or the last seconds of a film
		vlc.tellsAnything(40.seconds, 40.seconds) shouldBe true
		vlc.tellsAnything(5.seconds, 40.seconds) shouldBe false
	}

	test("an unknown player without a result was only left, that is no error") {
		val unknown = DefaultExternalPlayerApi()
		unknown.parseResult(ActivityResult(Activity.RESULT_CANCELED, null)) shouldBe ExternalPlayResult.Success(completed = false)
		(unknown.parseResult(ActivityResult(Activity.RESULT_OK, null)) as ExternalPlayResult.Success).tellsAnything(5.seconds, 2.hours) shouldBe false
		unknown.parseResult(ActivityResult(7, null)) shouldBe ExternalPlayResult.Failed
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
