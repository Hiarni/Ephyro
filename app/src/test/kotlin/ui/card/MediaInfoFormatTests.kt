package org.jellyfin.androidtv.ui.card

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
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

	test("the picture range with the Dolby Vision profile") {
		fun video(range: VideoRangeType, profile: Int? = null, kind: Int? = null) = detailStream(MediaStreamType.VIDEO)
			.copy(videoRangeType = range, dvProfile = profile, dvBlSignalCompatibilityId = kind)
		MediaInfoFormat.dynamicRange(video(VideoRangeType.DOVI_WITH_HDR10, 8, 1)) shouldBe "Dolby Vision 8.1"
		MediaInfoFormat.dynamicRange(video(VideoRangeType.DOVI, 5, 0)) shouldBe "Dolby Vision 5"
		MediaInfoFormat.dynamicRange(video(VideoRangeType.DOVI)) shouldBe "Dolby Vision"
		MediaInfoFormat.dynamicRange(video(VideoRangeType.HDR10_PLUS)) shouldBe "HDR10"
		MediaInfoFormat.dynamicRange(video(VideoRangeType.UNKNOWN)).shouldBeNull()
		MediaInfoFormat.hasHdr10Plus(video(VideoRangeType.HDR10_PLUS)) shouldBe true
		MediaInfoFormat.hasHdr10Plus(video(VideoRangeType.DOVI_WITH_HDR10_PLUS, 8, 1)) shouldBe true
		MediaInfoFormat.hasHdr10Plus(video(VideoRangeType.HDR10)) shouldBe false
	}

	test("aspect ratios people know, also from odd numbers") {
		MediaInfoFormat.aspectRatio("16:9", null, null) shouldBe "16:9"
		MediaInfoFormat.aspectRatio("427:240", 854, 480) shouldBe "16:9"
		MediaInfoFormat.aspectRatio("4:3", 720, 576) shouldBe "4:3"
		MediaInfoFormat.aspectRatio("2.40:1", 1920, 800) shouldBe "2,4:1"
		MediaInfoFormat.aspectRatio(null, 3840, 1608) shouldBe "2,39:1"
		MediaInfoFormat.aspectRatio("0:1", null, null).shouldBeNull()
	}

	test("file name, runtime and size per hour") {
		MediaInfoFormat.fileName("/media/Filme/Echo (2025).mkv") shouldBe "Echo (2025).mkv"
		MediaInfoFormat.fileName("D:\\Filme\\Echo.mkv") shouldBe "Echo.mkv"
		MediaInfoFormat.fileName(null).shouldBeNull()
		MediaInfoFormat.duration(108.minutes + 7.seconds) shouldBe "1:48:07"
		MediaInfoFormat.duration(42.minutes + 10.seconds) shouldBe "42:10"
		MediaInfoFormat.bytesPerHour(3_000, 90.minutes) shouldBe 2_000
		MediaInfoFormat.bytesPerHour(3_000, 5.seconds).shouldBeNull()
		MediaInfoFormat.bytesPerHour(null, 90.minutes).shouldBeNull()
	}

	test("sound from above stands on its own") {
		val atmos = audio("truehd", "Dolby TrueHD + Dolby Atmos")
		MediaInfoFormat.audioBase(atmos) shouldBe "Dolby TrueHD"
		MediaInfoFormat.spatialSound(atmos) shouldBe "Atmos"
		val dtsx = audio("dts", "DTS-HD MA + DTS:X")
		MediaInfoFormat.audioBase(dtsx) shouldBe "DTS-HD MA"
		MediaInfoFormat.spatialSound(dtsx) shouldBe "DTS:X"
		MediaInfoFormat.spatialSound(audio("ac3")).shouldBeNull()
	}

	test("colors by the name on the box") {
		MediaInfoFormat.colorSpace("bt2020nc") shouldBe "BT.2020"
		MediaInfoFormat.colorSpace("bt709") shouldBe "BT.709"
		MediaInfoFormat.colorSpace("unknown").shouldBeNull()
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
