package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.tv.details.FilePlayback
import org.jellyfin.androidtv.ui.tv.details.FilePlaybackMethod
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod

class FilePlaybackTests : FunSpec({
	val video = detailStream(MediaStreamType.VIDEO, 0)
	val audio = detailStream(MediaStreamType.AUDIO, 1)
	val converted = detailSource("a", video, audio).copy(supportsDirectPlay = false, transcodingUrl = "/videos/a/master.m3u8")

	fun of(vararg reasons: String) = FilePlayback.of(converted, reasons.toList())

	test("a file the device plays needs nothing from the server") {
		FilePlayback.of(detailSource("a", video, audio), emptyList()) shouldBe FilePlayback(FilePlaybackMethod.DIRECT)
	}

	test("only the container: picture and sound stay as they are") {
		of("ContainerNotSupported").method shouldBe FilePlaybackMethod.REPACKED
		of("SecondaryAudioNotSupported").method shouldBe FilePlaybackMethod.REPACKED
	}

	test("the sound alone") {
		val playback = of("AudioCodecNotSupported")
		playback.method shouldBe FilePlaybackMethod.CONVERTED
		playback.audioConverted shouldBe true
		playback.videoConverted shouldBe false
	}

	test("the picture, also when the bitrate is over the limit") {
		for (reason in listOf("VideoCodecNotSupported", "VideoRangeTypeNotSupported", "RefFramesNotSupported", "ContainerBitrateExceedsLimit")) {
			val playback = of(reason)
			playback.videoConverted shouldBe true
			playback.audioConverted shouldBe false
		}
	}

	test("the chosen subtitles are drawn into the picture") {
		fun subtitles(index: Int) = detailStream(MediaStreamType.SUBTITLE, index).copy(deliveryMethod = SubtitleDeliveryMethod.ENCODE)
		val source = converted.copy(mediaStreams = listOf(video, audio, subtitles(2)))
		val reasons = listOf("SubtitleCodecNotSupported")
		FilePlayback.of(source.copy(defaultSubtitleStreamIndex = 2), reasons).videoConverted shouldBe true
		FilePlayback.of(source.copy(defaultSubtitleStreamIndex = -1), reasons).videoConverted shouldBe false
	}

	test("set to always, the server converts what it wants") {
		FilePlayback.of(converted.copy(supportsDirectPlay = true), emptyList(), bySetting = true) shouldBe
			FilePlayback(FilePlaybackMethod.CONVERTED, bySetting = true)
	}

	test("neither the device nor the server can do anything with it") {
		FilePlayback.of(converted.copy(transcodingUrl = null), emptyList()).method shouldBe FilePlaybackMethod.IMPOSSIBLE
	}
})
