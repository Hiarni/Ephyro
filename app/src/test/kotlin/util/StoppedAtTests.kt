package org.jellyfin.androidtv.util

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems
import org.jellyfin.androidtv.util.sdk.stoppedAt
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.extensions.inWholeTicks
import java.util.UUID
import kotlin.time.Duration.Companion.minutes

class StoppedAtTests : FunSpec({
	test("a title goes on where it was stopped, but not from its beginning or its end") {
		fun item(runtime: Long?) = BaseItemDto(
			id = UUID.randomUUID(),
			type = BaseItemKind.MOVIE,
			runTimeTicks = runtime,
			userData = ItemTestItems.userData(played = false, favorite = false),
		)
		val film = item(100.minutes.inWholeTicks)
		film.stoppedAt(40.minutes).userData?.playbackPositionTicks shouldBe 40.minutes.inWholeTicks
		film.stoppedAt(2.minutes).userData?.playbackPositionTicks shouldBe 0
		film.stoppedAt(95.minutes).userData?.playbackPositionTicks shouldBe 0
		item(null).stoppedAt(2.minutes).userData?.playbackPositionTicks shouldBe 2.minutes.inWholeTicks
		// Live television starts where it is now
		val channel = item(null).copy(type = BaseItemKind.TV_CHANNEL)
		channel.stoppedAt(2.minutes) shouldBe channel
	}
})
