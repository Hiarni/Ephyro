package org.jellyfin.playback.jellyfin.mediastream

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.playback.core.mediastream.MediaStreamAudioTrack
import org.jellyfin.playback.core.mediastream.SubtitleDelivery
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod

private fun List<MediaStream>.deliveries() = filter { it.type == MediaStreamType.SUBTITLE }
	.associate { it.index to subtitleDeliveryOf(it) { path -> "https://demo.test$path" } }

class TracksTests : FunSpec({
	test("embedded subtitles count every one in the file, also those the server would draw, but no separate files") {
		listOf(
			subtitleStream(0, "ger", SubtitleDeliveryMethod.EXTERNAL, isExternal = true, deliveryUrl = "/0.srt"),
			mediaStream(MediaStreamType.VIDEO, 1),
			audioStream(2, "eng"),
			subtitleStream(3, "eng", SubtitleDeliveryMethod.ENCODE),
			subtitleStream(4, "eng", SubtitleDeliveryMethod.EMBED),
			subtitleStream(5, "ger", SubtitleDeliveryMethod.EMBED),
		).deliveries() shouldBe mapOf(
			0 to SubtitleDelivery.External("https://demo.test/0.srt"),
			3 to SubtitleDelivery.BurnIn,
			4 to SubtitleDelivery.Embedded(1),
			5 to SubtitleDelivery.Embedded(2),
		)
	}

	test("teletext is no track of the player: what follows it moves up") {
		val streams = listOf(
			mediaStream(MediaStreamType.VIDEO, 0),
			audioStream(1, "ger"),
			subtitleStream(2, "ger", SubtitleDeliveryMethod.ENCODE).copy(codec = "DVBTXT"),
			audioStream(3, "eng"),
			subtitleStream(4, "ger", SubtitleDeliveryMethod.EMBED).copy(codec = "DVBSUB"),
		)
		streams.deliveries() shouldBe mapOf(2 to SubtitleDelivery.BurnIn, 4 to SubtitleDelivery.Embedded(0))
		streams.toTracks { it }.filterIsInstance<MediaStreamAudioTrack>().associate { it.index to it.containerIndex } shouldBe mapOf(1 to 1, 3 to 2)
	}

	test("an HLS playlist counts only what is delivered in the stream") {
		listOf(
			subtitleStream(2, "eng", SubtitleDeliveryMethod.ENCODE),
			subtitleStream(3, "eng", SubtitleDeliveryMethod.EMBED),
			subtitleStream(4, "ger", SubtitleDeliveryMethod.EXTERNAL, deliveryUrl = "/4.vtt"),
			subtitleStream(5, "ger", SubtitleDeliveryMethod.HLS),
		).deliveries().getValue(5) shouldBe SubtitleDelivery.Embedded(1)
	}

	test("dropped subtitles and files without a url are not available") {
		listOf(
			subtitleStream(2, "eng", SubtitleDeliveryMethod.DROP),
			subtitleStream(3, "eng", null),
			subtitleStream(4, "eng", SubtitleDeliveryMethod.EXTERNAL),
		).deliveries().values.toSet() shouldBe setOf(SubtitleDelivery.None)
	}

	test("subtitles without a codec are kept, audio without one is not") {
		listOf(audioStream(1, "eng").copy(codec = null), subtitleStream(2, "eng").copy(codec = null))
			.toTracks { it }
			.map { it.codec } shouldBe listOf("")
	}

	test("audio is numbered as in the file, without the separate files in front") {
		listOf(
			subtitleStream(0, "ger", SubtitleDeliveryMethod.EXTERNAL, isExternal = true),
			subtitleStream(1, "eng", SubtitleDeliveryMethod.EXTERNAL, isExternal = true),
			mediaStream(MediaStreamType.VIDEO, 2).copy(codec = null),
			audioStream(3, "eng"),
			audioStream(4, "ger"),
			audioStream(5, "fre", isExternal = true),
		).toTracks { it }.filterIsInstance<MediaStreamAudioTrack>().associate { it.index to it.containerIndex } shouldBe
			mapOf(3 to 1, 4 to 2, 5 to null)
	}
})
