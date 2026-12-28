package org.jellyfin.playback.media3.exoplayer

import androidx.media3.common.C
import androidx.media3.exoplayer.Renderer
import io.github.peerless2012.ass.media.render.AssRenderer
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlin.time.Duration.Companion.milliseconds

class SubtitleShiftTests : FunSpec({
	fun renderer(type: Int) = mockk<Renderer>(relaxed = true) { every { trackType } returns type }

	test("only the subtitles get another time") {
		val video = renderer(C.TRACK_TYPE_VIDEO)
		val text = renderer(C.TRACK_TYPE_TEXT)
		val styled = mockk<AssRenderer>(relaxed = true) { every { trackType } returns C.TRACK_TYPE_NONE }
		val shift = SubtitleShift()
		val renderers = shiftedRenderersFactory({ _, _, _, _, _ -> arrayOf(video, text, styled) }, shift)
			.createRenderers(mockk(), mockk(), mockk(), mockk(), mockk())

		shift.delay = 500.milliseconds
		renderers.forEach { it.render(2_000_000, 7) }
		verify { video.render(2_000_000, 7) }
		verify { text.render(1_500_000, 7) }
		verify { styled.render(1_500_000, 7) }

		shift.delay = (-300).milliseconds
		renderers[1].render(2_000_000, 7)
		verify { text.render(2_300_000, 7) }
	}

	test("a video ends without waiting for subtitles that were moved behind its end") {
		val text = renderer(C.TRACK_TYPE_TEXT)
		every { text.isEnded } returns false
		every { text.hasReadStreamToEnd() } returns false
		val shifted = ShiftedRenderer(text, SubtitleShift())
		shifted.isEnded shouldBe false
		every { text.hasReadStreamToEnd() } returns true
		shifted.isEnded shouldBe true
	}
})
