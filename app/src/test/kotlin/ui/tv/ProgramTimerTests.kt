package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.livetv.createProgramTimerInfo
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import java.time.LocalDateTime
import java.util.UUID

class ProgramTimerTests : FunSpec({
	test("the recording of a broadcast names the service, channel and times the server gave as defaults") {
		val program = UUID.randomUUID()
		val channel = UUID.randomUUID()
		val start = LocalDateTime.of(2026, 12, 23, 4, 0)
		val timer = createProgramTimerInfo(
			program,
			SeriesTimerInfoDto(
				id = "defaults",
				serviceName = "Emby",
				channelId = channel,
				externalProgramId = "external",
				name = "News",
				startDate = start,
				endDate = start.plusMinutes(30),
				priority = 0,
				prePaddingSeconds = 60,
				postPaddingSeconds = 120,
			),
		)
		timer.id shouldBe null
		timer.programId shouldBe program.toString()
		timer.serviceName shouldBe "Emby"
		timer.channelId shouldBe channel
		timer.externalProgramId shouldBe "external"
		timer.startDate shouldBe start
		timer.endDate shouldBe start.plusMinutes(30)
		timer.prePaddingSeconds shouldBe 60
		timer.postPaddingSeconds shouldBe 120
	}
})
