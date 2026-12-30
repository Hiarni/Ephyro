package org.jellyfin.androidtv.ui.player

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.ui.player.video.PlayedTracks
import org.jellyfin.playback.core.mediastream.MediaStreamAudioTrack
import org.jellyfin.playback.core.mediastream.MediaStreamVideoTrack
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType

private fun details(type: MediaStreamType, index: Int, codec: String, profile: String? = null) = mockk<MediaStream>(relaxed = true) {
	every { this@mockk.type } returns type
	every { this@mockk.index } returns index
	every { this@mockk.codec } returns codec
	every { this@mockk.profile } returns profile
	every { channelLayout } returns null
}

private fun sound(index: Int, codec: String, channels: Int) = MediaStreamAudioTrack(codec, 0, channels, 48_000, index)

class PlayedTracksTests : FunSpec({
	val video = MediaStreamVideoTrack("hevc", 0, 3840, 2160, "HDR10")

	test("a channel has no details, the stream says enough") {
		PlayedTracks.of(listOf(video, sound(1, "ac3", 6)), emptyList(), 1) shouldBe PlayedTracks("HEVC · 3840×2160 · HDR10", "Dolby Digital 5.1")
	}

	test("a downloaded subtitle moves the numbers: the track that is heard is still the right one") {
		val details = listOf(
			details(MediaStreamType.AUDIO, 1, "dts", "DTS-HD MA"),
			details(MediaStreamType.AUDIO, 2, "aac"),
		)
		val tracks = listOf(sound(2, "dts", 6), sound(3, "aac", 2))
		PlayedTracks.of(tracks, details, 2) shouldBe PlayedTracks(null, "DTS-HD MA 5.1")
		PlayedTracks.of(tracks, details, 3) shouldBe PlayedTracks(null, "AAC Stereo")
	}
})
