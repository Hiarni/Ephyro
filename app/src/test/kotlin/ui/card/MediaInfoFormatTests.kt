package org.jellyfin.androidtv.ui.card

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.tv.detailSource
import org.jellyfin.androidtv.ui.tv.detailStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.VideoRangeType
import java.util.Locale

class MediaInfoFormatTests : FunSpec({
	val locale = Locale.getDefault()
	beforeSpec { Locale.setDefault(Locale.GERMANY) }
	afterSpec { Locale.setDefault(locale) }

	fun audio(codec: String?, profile: String? = null) = detailStream(MediaStreamType.AUDIO, codec = codec).copy(profile = profile)

	test("a card for every video and audio track, one for all subtitles with the default first") {
		val source = detailSource(
			"a",
			detailStream(MediaStreamType.SUBTITLE, 0),
			detailStream(MediaStreamType.AUDIO, 1),
			detailStream(MediaStreamType.VIDEO, 2),
			detailStream(MediaStreamType.AUDIO, 3),
			detailStream(MediaStreamType.SUBTITLE, 4, isDefault = true),
			detailStream(MediaStreamType.EMBEDDED_IMAGE, 5),
		)
		val cards = MediaInfoFormat.cards(source)
		cards.map { it.type to it.number } shouldContainExactly listOf(
			MediaStreamType.VIDEO to 1,
			MediaStreamType.AUDIO to 1,
			MediaStreamType.AUDIO to 2,
			MediaStreamType.SUBTITLE to 1,
		)
		cards.last().streams.map { it.index } shouldContainExactly listOf(4, 0)
		MediaInfoFormat.cards(detailSource("b")).shouldBeEmpty()
		MediaInfoFormat.cards(source.copy(mediaStreams = null)).shouldBeEmpty()
	}

	test("rates with the numbers of the language") {
		MediaInfoFormat.bitrate(5_940_000) shouldBe "5,9 Mbit/s"
		MediaInfoFormat.bitrate(809_400) shouldBe "809 kbit/s"
		MediaInfoFormat.frameRate(23.976f) shouldBe "23,976 fps"
		MediaInfoFormat.frameRate(24f) shouldBe "24 fps"
		MediaInfoFormat.sampleRate(44_100) shouldBe "44,1 kHz"
	}

	test("resolutions, also of cropped pictures") {
		MediaInfoFormat.resolutionLabel(3840, 1600) shouldBe "4K"
		MediaInfoFormat.resolutionLabel(2560, 1440) shouldBe "1440p"
		MediaInfoFormat.resolutionLabel(1920, 800) shouldBe "1080p"
		MediaInfoFormat.resolutionLabel(1280, 536) shouldBe "720p"
		MediaInfoFormat.resolutionLabel(640, 360) shouldBe "360p"
		MediaInfoFormat.resolutionLabel(null, 360).shouldBeNull()
	}

	test("names of the codecs") {
		MediaInfoFormat.videoCodec("H265") shouldBe "HEVC"
		MediaInfoFormat.videoCodec("av1") shouldBe "AV1"
		MediaInfoFormat.videoCodec("xyz") shouldBe "XYZ"
		MediaInfoFormat.videoCodec("").shouldBeNull()
		MediaInfoFormat.audioCodec(audio("eac3", "Dolby Digital Plus + Dolby Atmos")) shouldBe "Dolby Digital Plus Atmos"
		MediaInfoFormat.audioCodec(audio("truehd")) shouldBe "Dolby TrueHD"
		MediaInfoFormat.audioCodec(audio("dts", "DTS-HD MA")) shouldBe "DTS-HD MA"
		MediaInfoFormat.audioCodec(audio("pcm_s16le")) shouldBe "PCM"
		MediaInfoFormat.audioCodec(audio(null)).shouldBeNull()
		MediaInfoFormat.subtitleCodec("subrip") shouldBe "SRT"
		MediaInfoFormat.subtitleCodec("PGSSUB") shouldBe "PGS"
	}

	test("the picture range, Dolby Vision whatever its fallback") {
		MediaInfoFormat.videoRange(VideoRangeType.DOVI_WITH_HDR10) shouldBe "Dolby Vision"
		MediaInfoFormat.videoRange(VideoRangeType.HDR10) shouldBe "HDR10"
		MediaInfoFormat.videoRange(VideoRangeType.UNKNOWN).shouldBeNull()
	}

	test("channels by their layout, else by their number") {
		fun channels(layout: String?, count: Int?) =
			MediaInfoFormat.channels(detailStream(MediaStreamType.AUDIO).copy(channelLayout = layout, channels = count))
		channels("5.1(side)", 6) shouldBe "5.1"
		channels("stereo", 2) shouldBe "Stereo"
		channels(null, 8) shouldBe "7.1"
		channels(null, null).shouldBeNull()
	}
})
