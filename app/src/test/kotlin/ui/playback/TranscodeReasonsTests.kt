package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.R

class TranscodeReasonsTests : FunSpec({
	test("server reasons are grouped into a few words, each once") {
		transcodeReasonResources(
			listOf("VideoCodecNotSupported", "VideoLevelNotSupported", "AudioCodecNotSupported", "SubtitleCodecNotSupported")
		) shouldBe listOf(R.string.transcode_reason_video, R.string.transcode_reason_audio, R.string.transcode_reason_subtitle)
	}

	test("bitrate reasons win over the stream they belong to") {
		transcodeReasonResources(listOf("VideoBitrateNotSupported", "ContainerBitrateExceedsLimit")) shouldBe
			listOf(R.string.transcode_reason_bitrate)
	}

	test("unknown reasons are reported as other") {
		transcodeReasonResources(listOf("StreamCountExceedsLimit")) shouldBe listOf(R.string.transcode_reason_other)
		transcodeReasonResources(listOf("DirectPlayError")) shouldBe listOf(R.string.transcode_reason_direct_play_error)
		transcodeReasonResources(listOf("ContainerNotSupported")) shouldBe listOf(R.string.transcode_reason_container)
	}
})
