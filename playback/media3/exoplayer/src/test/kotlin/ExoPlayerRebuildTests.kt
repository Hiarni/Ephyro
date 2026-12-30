package org.jellyfin.playback.media3.exoplayer

import androidx.media3.datasource.DataSource
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import org.jellyfin.playback.core.queue.QueueEntry
import kotlin.time.Duration.Companion.seconds

class ExoPlayerRebuildTests : FunSpec({
	val dataSource = mockk<DataSource.Factory>()
	val base = ExoPlayerOptions(
		preferFfmpeg = false,
		enableDebugLogging = false,
		enableLibass = false,
		baseDataSourceFactory = dataSource,
		minBufferDuration = 50.seconds,
		maxBufferDuration = 120.seconds,
		bufferForPlaybackDuration = 2.seconds,
		bufferForPlaybackAfterRebufferDuration = 5.seconds,
		targetBufferBytes = 200 * 1024 * 1024,
		tunneling = false,
		audioNightMode = false,
	)

	test("same options need nothing") {
		rebuildDecision(base, base.copy()) shouldBe RebuildDecision.NONE
	}

	val table = listOf(
		"FFmpeg preference" to base.copy(preferFfmpeg = true) to RebuildDecision.REBUILD,
		"libass" to base.copy(enableLibass = true) to RebuildDecision.REBUILD,
		"min buffer" to base.copy(minBufferDuration = 80.seconds) to RebuildDecision.REBUILD,
		"max buffer" to base.copy(maxBufferDuration = 240.seconds) to RebuildDecision.REBUILD,
		"buffer for playback" to base.copy(bufferForPlaybackDuration = 5.seconds) to RebuildDecision.REBUILD,
		"buffer after rebuffer" to base.copy(bufferForPlaybackAfterRebufferDuration = 10.seconds) to RebuildDecision.REBUILD,
		"buffer back to the player's own" to base.copy(minBufferDuration = null, maxBufferDuration = null) to RebuildDecision.REBUILD,
		"buffer bytes" to base.copy(targetBufferBytes = 300 * 1024 * 1024) to RebuildDecision.REBUILD,
		"buffer bytes back to the player's own" to base.copy(targetBufferBytes = null) to RebuildDecision.REBUILD,
		"data source" to base.copy(baseDataSourceFactory = mockk()) to RebuildDecision.REBUILD,
		"tunneling" to base.copy(tunneling = true) to RebuildDecision.PARAMETERS,
		"tunneling and FFmpeg" to base.copy(tunneling = true, preferFfmpeg = true) to RebuildDecision.REBUILD,
		"tunneling and buffer" to base.copy(tunneling = true, maxBufferDuration = 240.seconds) to RebuildDecision.REBUILD,
		"night mode" to base.copy(audioNightMode = true) to RebuildDecision.NONE,
		"delay of the sound" to base.copy(audioDelay = 5.seconds) to RebuildDecision.NONE,
		"debug logging" to base.copy(enableDebugLogging = true) to RebuildDecision.NONE,
	)

	for ((change, expected) in table) {
		val (name, changed) = change
		test("$name changed: $expected") {
			rebuildDecision(base, changed) shouldBe expected
			// The way back needs the same
			rebuildDecision(changed, base) shouldBe expected
		}
	}

	test("options built again with the default data source need nothing") {
		rebuildDecision(ExoPlayerOptions(), ExoPlayerOptions()) shouldBe RebuildDecision.NONE
		rebuildDecision(ExoPlayerOptions(), ExoPlayerOptions(tunneling = true)) shouldBe RebuildDecision.PARAMETERS
	}

	test("a seek made before the first item goes to the rebuilt player") {
		pendingSeekPosition(timelineEmpty = true, positionMs = 2_400_000) shouldBe 2_400_000
	}

	test("nothing to carry over without a pending seek or with items in the player") {
		pendingSeekPosition(timelineEmpty = true, positionMs = 0) shouldBe null
		pendingSeekPosition(timelineEmpty = false, positionMs = 2_400_000) shouldBe null
	}

	test("a preload without a running session is dropped and starts none") {
		var optionReads = 0
		// A strict context: building a player would fail, so the preload must not get that far
		val backend = ExoPlayerBackend(mockk()) { optionReads++; base }

		backend.prepareItem(QueueEntry())

		optionReads shouldBe 0
	}
})
