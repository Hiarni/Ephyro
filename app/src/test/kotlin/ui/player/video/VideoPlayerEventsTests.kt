package org.jellyfin.androidtv.ui.player.video

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.R
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.playbackevent.PlaybackEvent
import org.jellyfin.playback.jellyfin.playbackevent.StreamFailure

class VideoPlayerEventsTests : FunSpec({
	val entry = QueueEntry()

	test("each reason has the legacy player's message") {
		StreamFailure.entries.associateWith { it.message } shouldBe mapOf(
			StreamFailure.NOT_ALLOWED to R.string.msg_playback_not_allowed,
			StreamFailure.NO_COMPATIBLE_STREAM to R.string.msg_playback_incompatible,
			StreamFailure.RATE_LIMIT_EXCEEDED to R.string.msg_playback_restricted,
			StreamFailure.UNKNOWN to R.string.msg_cannot_play,
		)
	}

	test("the player closes when nothing plays anymore, not for a retry or a notice") {
		PlaybackEvent.TooManyErrors(entry).closesPlayer shouldBe true
		PlaybackEvent.StreamFailed(entry, StreamFailure.UNKNOWN).closesPlayer shouldBe true
		PlaybackEvent.Retrying(entry, liveDirectFailed = false).closesPlayer shouldBe false
		PlaybackEvent.ItemMissing(entry, hasNext = false).closesPlayer shouldBe false
		PlaybackEvent.TranscodeNotice(entry, emptyList(), bySetting = true).closesPlayer shouldBe false
	}
})
