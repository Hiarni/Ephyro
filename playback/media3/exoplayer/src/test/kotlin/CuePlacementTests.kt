package org.jellyfin.playback.media3.exoplayer

import androidx.media3.common.text.Cue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe

class CuePlacementTests : FunSpec({
	fun text(line: Float, anchor: Int = Cue.ANCHOR_TYPE_END, type: Int = Cue.LINE_TYPE_FRACTION) =
		Cue.Builder().setText("a").setLine(line, type).setLineAnchor(anchor).build()

	test("without anything in the way nothing moves") {
		val cues = listOf(text(0.9f))
		cues.above(1f) shouldBe cues
		cues.above(0.95f) shouldBe cues
	}

	test("cues that would be covered move up together, those at the top stay") {
		val moved = listOf(text(0.1f), text(0.8f), text(0.9f)).above(0.6f)
		moved[0].line shouldBe (0.1f plusOrMinus 0.001f)
		moved[1].line shouldBe (0.5f plusOrMinus 0.001f)
		moved[2].line shouldBe (0.6f plusOrMinus 0.001f)
	}

	test("a line counted from the bottom moves too, text without a place is left to the padding") {
		val moved = listOf(text(-1f, type = Cue.LINE_TYPE_NUMBER), Cue.Builder().setText("a").build()).above(0.7f)
		moved[0].lineType shouldBe Cue.LINE_TYPE_FRACTION
		moved[0].line shouldBe (0.7f plusOrMinus 0.001f)
		moved[1].line shouldBe Cue.DIMEN_UNSET
	}
})
