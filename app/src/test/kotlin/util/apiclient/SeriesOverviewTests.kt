package org.jellyfin.androidtv.util.apiclient

import android.content.Context
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto

class SeriesOverviewTests : FunSpec({
	test("a recording on single days of the week has no pattern, and the text does not say null") {
		val context = mockk<Context>(relaxed = true) { every { getString(any()) } returns "text" }
		val timer = mockk<SeriesTimerInfoDto>(relaxed = true) {
			every { dayPattern } returns null
			every { channelName } returns "One"
			every { prePaddingSeconds } returns 0
			every { postPaddingSeconds } returns 0
		}
		timer.getSeriesOverview(context) shouldNotContain "null"
	}
})
