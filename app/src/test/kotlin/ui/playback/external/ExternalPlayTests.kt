package org.jellyfin.androidtv.ui.playback.external

import android.app.Activity
import androidx.activity.result.ActivityResult
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlin.time.Duration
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
import org.jellyfin.sdk.model.extensions.inWholeTicks

private fun started(runtime: Duration?, position: Duration = Duration.ZERO, at: Long = 0, server: UUID? = null, user: UUID? = null) = ExternalPlayItem(
	id = UUID.randomUUID().toString(),
	mediaSourceId = null,
	type = BaseItemKind.MOVIE,
	runTimeTicks = runtime?.inWholeTicks,
	component = "org.videolan.vlc/.Player",
	serverId = server?.toString(),
	userId = user?.toString(),
	startedAt = at,
	startTicks = position.inWholeTicks,
)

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

	test("a film gone on with near its end is over when the rest was played, not after its whole length") {
		val end = ExternalPlayResult.Success()
		val booted = 3.hours.inWholeMilliseconds
		val item = started(2.hours, position = 2.hours - 30.seconds, at = booted)
		item.isTold(end, now = booted + 30_000) shouldBe true
		item.isTold(end, now = booted + 5_000) shouldBe false
		started(2.hours, at = booted).isTold(end, now = booted + 30_000) shouldBe false
		started(null, at = booted).isTold(end, now = booted + 90_000) shouldBe true
	}

	test("an unknown player without a result was only left, that is no error") {
		val unknown = DefaultExternalPlayerApi()
		unknown.parseResult(ActivityResult(Activity.RESULT_CANCELED, null)) shouldBe ExternalPlayResult.Success(completed = false)
		(unknown.parseResult(ActivityResult(Activity.RESULT_OK, null)) as ExternalPlayResult.Success).tellsAnything(5.seconds, 2.hours) shouldBe false
		unknown.parseResult(ActivityResult(7, null)) shouldBe ExternalPlayResult.Failed
	}

	test("the position goes to the account that started the film, whoever is signed in now") {
		val (server, starter, other) = List(3) { UUID.randomUUID() }
		val item = started(5.minutes, server = server, user = starter)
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
		val item = started(5.minutes, position = 1.minutes, at = 7)
		Json.decodeFromString<ExternalPlayItem>(Json.encodeToString(item)) shouldBe item
	}
})
