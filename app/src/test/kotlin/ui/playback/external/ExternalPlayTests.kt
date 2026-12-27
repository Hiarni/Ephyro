package org.jellyfin.androidtv.ui.playback.external

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.Json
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

	test("what was started survives the end of the app") {
		val item = ExternalPlayItem(UUID.randomUUID().toString(), null, BaseItemKind.EPISODE, 5, "org.videolan.vlc/.Player")
		Json.decodeFromString<ExternalPlayItem>(Json.encodeToString(item)) shouldBe item
	}
})
