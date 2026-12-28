package org.jellyfin.androidtv.util.profile

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.collections.shouldContainAll
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.jellyfin.androidtv.constant.Codec
import org.jellyfin.sdk.model.api.CodecProfile
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.DlnaProfileType
import org.jellyfin.sdk.model.api.ProfileConditionType
import org.jellyfin.sdk.model.api.ProfileConditionValue
import org.jellyfin.sdk.model.api.VideoRangeType

class DeviceProfileRangeTypeTests : FunSpec({
	beforeEach {
		mockkObject(KnownDefects)
		every { KnownDefects.hevcDoviHdr10PlusBug } returns false
		every { KnownDefects.unreportedDoviProfile7Support } returns false
	}

	afterEach { unmockkObject(KnownDefects) }

	fun profile(
		dolbyVision: Boolean,
		hdr10: Boolean = true,
		hdr10Plus: Boolean = false,
		disabled: Set<VideoRangeType> = emptySet(),
		fmp4: Boolean = false,
	): DeviceProfile = createDeviceProfile(
		mediaTest = mockk(relaxed = true) {
			every { supportsHevc() } returns true
			every { supportsHevcMain10() } returns true
			every { supportsHevcHDR10() } returns hdr10
			every { supportsHevcHDR10Plus() } returns hdr10Plus
			every { supportsHevcDolbyVision() } returns dolbyVision
		},
		maxBitrate = 100_000_000,
		isAC3PrefEnabled = true,
		isEAC3PrefEnabled = true,
		isDTSPrefEnabled = true,
		isTrueHDPrefEnabled = false,
		downMixAudio = false,
		assDirectPlay = false,
		pgsDirectPlay = false,
		userAVCLevel = null,
		userHEVCLevel = null,
		forceEnabledHdr = emptySet(),
		forceDisabledHdr = disabled,
		fmp4TranscodingEnabled = fmp4,
	)

	fun DeviceProfile.hevcRanges(container: String? = null): List<CodecProfile> = codecProfiles.filter { profile ->
		profile.codec == Codec.Video.HEVC && profile.container == container &&
			profile.conditions.any { it.property == ProfileConditionValue.VIDEO_RANGE_TYPE }
	}

	fun CodecProfile.ranges() = conditions.single().run {
		condition shouldBe ProfileConditionType.EQUALS_ANY
		value!!.split('|')
	}

	fun DeviceProfile.videoContainers() = transcodingProfiles.filter { it.type == DlnaProfileType.VIDEO }.map { it.container }

	test("Dolby Vision is named as supported, or the server drops it when it repacks a file") {
		val ranges = profile(dolbyVision = true).hevcRanges().single().ranges()
		ranges shouldContainAll listOf(VideoRangeType.SDR, VideoRangeType.HDR10, VideoRangeType.DOVI, VideoRangeType.DOVI_WITH_HDR10).map { it.serialName }
		ranges shouldNotContain VideoRangeType.DOVI_INVALID.serialName
		ranges shouldNotContain VideoRangeType.UNKNOWN.serialName
	}

	test("Dolby Vision without a picture below it comes in fMP4, everything else stays in MPEG-TS") {
		val profile = profile(dolbyVision = true)
		profile.videoContainers() shouldBe listOf(Codec.Container.TS, Codec.Container.MP4)
		// The same sound in both: a file with DTS must not be drawn to fMP4
		profile.transcodingProfiles.filter { it.type == DlnaProfileType.VIDEO }.map { it.audioCodec }.distinct().size shouldBe 1

		val inTs = profile.hevcRanges(Codec.Container.TS).single().ranges()
		inTs shouldNotContain VideoRangeType.DOVI.serialName
		inTs shouldContain VideoRangeType.DOVI_WITH_HDR10.serialName

		profile(dolbyVision = true, fmp4 = true).hevcRanges(Codec.Container.TS).single().ranges().filter { it.startsWith("DOVI") }.shouldBeEmpty()
	}

	test("without Dolby Vision only the picture below it plays, in MPEG-TS") {
		val profile = profile(dolbyVision = false)
		val ranges = profile.hevcRanges().single().ranges()
		ranges shouldNotContain VideoRangeType.DOVI.serialName
		ranges shouldContain VideoRangeType.DOVI_WITH_HDR10.serialName
		profile.hevcRanges(Codec.Container.TS).shouldBeEmpty()
		profile.videoContainers() shouldBe listOf(Codec.Container.TS)
	}

	test("a device with HDR10 plays HDR10+ as HDR10, one without neither") {
		val plus = listOf(VideoRangeType.HDR10_PLUS, VideoRangeType.DOVI_WITH_HDR10_PLUS).map { it.serialName }
		profile(dolbyVision = false).hevcRanges().single().ranges() shouldContainAll plus
		val sdr = profile(dolbyVision = false, hdr10 = false).hevcRanges().single().ranges()
		(plus + VideoRangeType.HDR10.serialName).forEach { sdr shouldNotContain it }
	}

	test("HDR10+ turned off by the user is converted, although the server takes it for HDR10") {
		val profile = profile(dolbyVision = false, disabled = setOf(VideoRangeType.HDR10_PLUS))
		val (supported, disabled) = profile.hevcRanges()
		supported.ranges() shouldNotContain VideoRangeType.HDR10_PLUS.serialName
		disabled.conditions.single().condition shouldBe ProfileConditionType.NOT_EQUALS
		disabled.applyConditions.single().value shouldBe VideoRangeType.HDR10_PLUS.serialName
	}
})
