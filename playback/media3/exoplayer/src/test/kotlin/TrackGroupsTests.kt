package org.jellyfin.playback.media3.exoplayer

import android.text.TextUtils
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.jellyfin.playback.core.mediastream.MediaStreamAudioTrack
import org.jellyfin.playback.core.mediastream.MediaStreamSubtitleTrack
import org.jellyfin.playback.core.mediastream.SubtitleDelivery
import org.jellyfin.playback.media3.exoplayer.mapping.getSubtitleFileMimeType

private fun video(id: String) = TrackGroupCandidate(C.TRACK_TYPE_VIDEO, id, listOf("1"))
private fun audio(id: String, supported: Boolean = true) = TrackGroupCandidate(C.TRACK_TYPE_AUDIO, id, listOf("2"), supported)
private fun text(id: String, formatId: String? = "3") = TrackGroupCandidate(C.TRACK_TYPE_TEXT, id, listOf(formatId))

private fun audioTrack(containerIndex: Int?) =
	MediaStreamAudioTrack(codec = "aac", bitrate = 0, channels = 2, sampleRate = 0, index = 9, containerIndex = containerIndex)

private fun subtitle(index: Int, delivery: SubtitleDelivery) = MediaStreamSubtitleTrack(codec = "subrip", index = index, delivery = delivery)

class TrackGroupsTests : FunSpec({
	test("audio is found by its number in the file, with and without separate files") {
		findAudioGroup(listOf(video("0"), audio("1"), audio("2")), audioTrack(2)) shouldBe 2
		findAudioGroup(listOf(video("0:0"), audio("0:1"), audio("0:2"), text("1:0")), audioTrack(1)) shouldBe 1
	}

	test("audio that is not there, not decodable or without a readable number is not found") {
		val groups = listOf(video("0"), audio("1", supported = false), audio("main"))

		findAudioGroup(groups, audioTrack(1)).shouldBeNull()
		findAudioGroup(groups, audioTrack(2)).shouldBeNull()
		// The number of the video
		findAudioGroup(groups, audioTrack(0)).shouldBeNull()
		findAudioGroup(groups, audioTrack(null)).shouldBeNull()
	}

	test("embedded subtitles are counted without the added files, wherever those are") {
		val groups = listOf(
			text("1:0", "1:JF_EXTERNAL:0"),
			video("0:0"),
			audio("0:1"),
			text("0:2"),
			text("0:3", null),
		)

		findSubtitleGroup(groups, subtitle(3, SubtitleDelivery.Embedded(0))) shouldBe 3
		findSubtitleGroup(groups, subtitle(4, SubtitleDelivery.Embedded(1))) shouldBe 4
		findSubtitleGroup(groups, subtitle(5, SubtitleDelivery.Embedded(2))).shouldBeNull()
	}

	test("a separate file is found by the end of its id, whole numbers only") {
		val groups = listOf(video("0:0"), text("1:0", "1:JF_EXTERNAL:11"), text("2:0", "2:JF_EXTERNAL:1"))
		val external = SubtitleDelivery.External("https://demo.test/1.srt")

		findSubtitleGroup(groups, subtitle(1, external)) shouldBe 2
		findSubtitleGroup(groups, subtitle(11, external)) shouldBe 1
		findSubtitleGroup(groups, subtitle(2, external)).shouldBeNull()
	}

	test("subtitles that need the server have no group") {
		findSubtitleGroup(listOf(text("0")), subtitle(1, SubtitleDelivery.BurnIn)).shouldBeNull()
		findSubtitleGroup(listOf(text("0")), subtitle(1, SubtitleDelivery.None)).shouldBeNull()
	}

	test("the type of a subtitle file comes from its url first, then from the codec") {
		// Not part of the JVM's Android stubs, used by the player's own mime type lookup
		mockkStatic(TextUtils::class)
		every { TextUtils.isEmpty(any()) } answers { firstArg<CharSequence?>().isNullOrEmpty() }

		getSubtitleFileMimeType("ass", "https://demo.test/Subtitles/1/0/Stream.vtt?ApiKey=x.srt") shouldBe MimeTypes.TEXT_VTT
		getSubtitleFileMimeType("subrip", "https://demo.test/Stream") shouldBe MimeTypes.APPLICATION_SUBRIP
		getSubtitleFileMimeType("odd", "https://demo.test/Stream.xyz") shouldBe "xyz"

		unmockkStatic(TextUtils::class)
	}
})
