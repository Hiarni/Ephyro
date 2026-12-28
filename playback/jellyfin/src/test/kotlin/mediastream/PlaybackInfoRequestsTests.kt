package org.jellyfin.playback.jellyfin.mediastream

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.TranscodePolicy
import org.jellyfin.playback.jellyfin.track.TrackLanguageMemory
import org.jellyfin.playback.jellyfin.track.TrackTrait
import org.jellyfin.sdk.model.deviceprofile.buildDeviceProfile
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.DlnaProfileType
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.MediaProtocol
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaSourceType
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import java.util.UUID

internal val movieId: UUID = UUID.fromString("6f1d1c2a-3b4c-4d5e-8f90-a1b2c3d4e5f6")
internal val channelId: UUID = UUID.fromString("0a0b0c0d-1111-2222-3333-444455556666")

internal fun movie(sources: List<MediaSourceInfo>? = null) = BaseItemDto(
	id = movieId,
	type = BaseItemKind.MOVIE,
	mediaType = MediaType.VIDEO,
	mediaSources = sources,
)

internal fun channel() = BaseItemDto(id = channelId, type = BaseItemKind.TV_CHANNEL, mediaType = MediaType.VIDEO)

internal fun song() = BaseItemDto(id = movieId, type = BaseItemKind.AUDIO, mediaType = MediaType.AUDIO)

internal fun audioStream(index: Int, language: String?, isExternal: Boolean = false) =
	mediaStream(MediaStreamType.AUDIO, index, language, isExternal)

internal fun subtitleStream(
	index: Int,
	language: String?,
	delivery: SubtitleDeliveryMethod? = SubtitleDeliveryMethod.EMBED,
	isExternal: Boolean = false,
	deliveryUrl: String? = null,
) = mediaStream(MediaStreamType.SUBTITLE, index, language, isExternal).copy(
	codec = "subrip",
	deliveryMethod = delivery,
	deliveryUrl = deliveryUrl,
	displayTitle = "Subtitles $index",
)

internal fun mediaStream(type: MediaStreamType, index: Int, language: String? = null, isExternal: Boolean = false) = MediaStream(
	type = type,
	index = index,
	language = language,
	codec = "aac",
	isInterlaced = false,
	isDefault = false,
	isForced = false,
	isHearingImpaired = false,
	isExternal = isExternal,
	isTextSubtitleStream = false,
	supportsExternalStream = false,
	isAvc = false,
	isAnamorphic = false,
)

/** A media source as the server answers it, playable directly unless said otherwise. */
internal fun source(
	id: String = "6f1d1c2a3b4c4d5e8f90a1b2c3d4e5f6",
	protocol: MediaProtocol = MediaProtocol.FILE,
	isRemote: Boolean = false,
	path: String? = "/media/movie.mkv",
	container: String? = "mkv",
	directPlay: Boolean = true,
	directStream: Boolean = true,
	transcoding: Boolean = true,
	transcodingUrl: String? = null,
	liveStreamId: String? = null,
	streams: List<MediaStream>? = null,
	defaultAudioStreamIndex: Int? = null,
	defaultSubtitleStreamIndex: Int? = null,
) = MediaSourceInfo(
	protocol = protocol,
	id = id,
	path = path,
	type = MediaSourceType.DEFAULT,
	container = container,
	isRemote = isRemote,
	readAtNativeFramerate = false,
	ignoreDts = false,
	ignoreIndex = false,
	genPtsInput = false,
	supportsTranscoding = transcoding,
	supportsDirectStream = directStream,
	supportsDirectPlay = directPlay,
	isInfiniteStream = liveStreamId != null,
	useMostCompatibleTranscodingProfile = false,
	requiresOpening = false,
	requiresClosing = false,
	requiresLooping = false,
	supportsProbing = true,
	transcodingSubProtocol = MediaStreamProtocol.HTTP,
	transcodingUrl = transcodingUrl,
	transcodingContainer = transcodingUrl?.let { "ts" },
	liveStreamId = liveStreamId,
	mediaStreams = streams,
	defaultAudioStreamIndex = defaultAudioStreamIndex,
	defaultSubtitleStreamIndex = defaultSubtitleStreamIndex,
	hasSegments = false,
)

private val profile = buildDeviceProfile { }

private fun request(item: BaseItemDto, options: StreamOptions?, mediaSourceId: String? = null) =
	createPlaybackInfoDto(item, options, mediaSourceId, profile)

private fun PlaybackInfoDto.flags() = Triple(enableDirectPlay, enableDirectStream, enableTranscoding)

class PlaybackInfoRequestsTests : FunSpec({
	test("auto allows direct play, direct stream and transcoding") {
		request(movie(), StreamOptions()).flags() shouldBe Triple(true, true, true)
	}

	test("always turns off direct play and direct stream") {
		request(movie(), StreamOptions(transcodePolicy = TranscodePolicy.ALWAYS)).flags() shouldBe Triple(false, false, true)
	}

	test("never turns off transcoding") {
		request(movie(), StreamOptions(transcodePolicy = TranscodePolicy.NEVER)).flags() shouldBe Triple(true, true, false)
	}

	test("after player errors direct play and then direct stream are turned off, for live TV too") {
		for (item in listOf(movie(), channel())) {
			request(item, StreamOptions(enableDirectPlay = false)).flags() shouldBe Triple(false, true, true)
			request(item, StreamOptions(enableDirectPlay = false, enableDirectStream = false)).flags() shouldBe Triple(false, false, true)
		}
	}

	test("live TV ignores the transcode policy") {
		for (policy in TranscodePolicy.entries) {
			request(channel(), StreamOptions(transcodePolicy = policy)).flags() shouldBe Triple(true, true, true)
		}
	}

	test("live TV without live direct play is never played directly") {
		request(channel(), StreamOptions(liveDirect = false)).flags() shouldBe Triple(false, true, true)
		// The setting only applies to channels
		request(movie(), StreamOptions(liveDirect = false)).flags() shouldBe Triple(true, true, true)
	}

	test("a TV channel opens its live stream, with or without options") {
		request(channel(), StreamOptions()).autoOpenLiveStream shouldBe true
		request(channel(), null).autoOpenLiveStream shouldBe true
	}

	test("a video started by the app may open live streams like the legacy player, music does not") {
		request(movie(), StreamOptions()).autoOpenLiveStream shouldBe true
		request(song(), null).autoOpenLiveStream shouldBe false
	}

	test("the request carries start position, tracks, burn-in, bitrate and media source") {
		val dto = request(
			movie(),
			StreamOptions(
				startTicks = 600_000_000,
				maxStreamingBitrate = 20_000_000,
				audioStreamIndex = 2,
				subtitleStreamIndex = 4,
				burnInSubtitles = true,
			),
			mediaSourceId = "source-1",
		)

		dto.startTimeTicks shouldBe 600_000_000
		dto.maxStreamingBitrate shouldBe 20_000_000
		dto.audioStreamIndex shouldBe 2
		dto.subtitleStreamIndex shouldBe 4
		dto.alwaysBurnInSubtitleWhenTranscoding shouldBe true
		dto.mediaSourceId shouldBe "source-1"
		dto.deviceProfile shouldBe profile
		dto.allowVideoStreamCopy shouldBe true
		dto.allowAudioStreamCopy shouldBe true
	}

	test("after the last try with the original picture the server may not copy it anymore") {
		val dto = request(movie(), StreamOptions(enableDirectPlay = false, enableDirectStream = false, allowStreamCopy = false))
		dto.allowVideoStreamCopy shouldBe false
		dto.allowAudioStreamCopy shouldBe false
	}

	test("a negative audio index is left out so the server picks its default") {
		request(movie(), StreamOptions(audioStreamIndex = -1)).audioStreamIndex.shouldBeNull()
	}

	test("a subtitle index of -1 asks for no subtitles") {
		request(movie(), StreamOptions(subtitleStreamIndex = -1)).subtitleStreamIndex shouldBe -1
	}

	test("live TV has no start position and no chosen media source") {
		val dto = request(channel(), StreamOptions(startTicks = 600_000_000), mediaSourceId = "source-1")

		dto.startTimeTicks.shouldBeNull()
		dto.mediaSourceId.shouldBeNull()
	}

	test("without options everything stays as before: all allowed, no start, no tracks, no burn-in") {
		val dto = request(song(), null, mediaSourceId = "source-1")

		dto.flags() shouldBe Triple(true, true, true)
		dto.startTimeTicks.shouldBeNull()
		dto.audioStreamIndex.shouldBeNull()
		dto.subtitleStreamIndex.shouldBeNull()
		dto.alwaysBurnInSubtitleWhenTranscoding.shouldBeNull()
		dto.mediaSourceId shouldBe "source-1"
	}

	test("the requested media source is chosen, otherwise the first") {
		val first = source(id = "a")
		val second = source(id = "b")

		selectMediaSource(listOf(first, second), "b") shouldBe second
		selectMediaSource(listOf(first, second), "missing") shouldBe first
		selectMediaSource(listOf(first, second), null) shouldBe first
		selectMediaSource(emptyList(), null).shouldBeNull()
	}

	test("remote, HTTP and strm sources are kept, not filtered out") {
		val strm = source(id = "strm", protocol = MediaProtocol.HTTP, isRemote = true, path = "https://cdn.test/movie.mp4")

		selectMediaSource(listOf(strm), null) shouldBe strm
	}

	test("a remote source plays directly from its own address, any other through the server") {
		source(protocol = MediaProtocol.HTTP, isRemote = true, path = "https://cdn.test/movie.mp4").remoteDirectPlayUrl shouldBe
			"https://cdn.test/movie.mp4"
		source(protocol = MediaProtocol.FILE, isRemote = false).remoteDirectPlayUrl.shouldBeNull()
		source(protocol = MediaProtocol.HTTP, isRemote = false, path = "http://tuner.local/ch1").remoteDirectPlayUrl.shouldBeNull()
		source(protocol = MediaProtocol.HTTP, isRemote = true, path = null).remoteDirectPlayUrl.shouldBeNull()
	}

	test("conversion method: direct play first, then remux, then transcode, as far as the request allows") {
		val url = "/videos/1/master.m3u8?TranscodeReasons=VideoCodecNotSupported"
		val auto = request(movie(), StreamOptions())
		val always = request(movie(), StreamOptions(transcodePolicy = TranscodePolicy.ALWAYS))
		val never = request(movie(), StreamOptions(transcodePolicy = TranscodePolicy.NEVER))

		chooseConversionMethod(source(), auto) shouldBe MediaConversionMethod.None
		chooseConversionMethod(source(directPlay = false, transcodingUrl = url), auto) shouldBe MediaConversionMethod.Remux
		chooseConversionMethod(source(directPlay = false, directStream = false, transcodingUrl = url), auto) shouldBe
			MediaConversionMethod.Transcode
		// The server should not offer it, but a direct play it offers anyway is not taken with "always"
		chooseConversionMethod(source(transcodingUrl = url), always) shouldBe MediaConversionMethod.Transcode
		chooseConversionMethod(source(directPlay = false, directStream = false, transcodingUrl = url), never).shouldBeNull()
		// Without a url there is nothing to stream
		chooseConversionMethod(source(directPlay = false), auto).shouldBeNull()
	}

	test("transcode reasons are read from the transcoding url") {
		val url = "/videos/1/master.m3u8?MediaSourceId=a&TranscodeReasons=VideoCodecNotSupported,AudioCodecNotSupported"
		transcodeReasonsFromUrl(url) shouldBe listOf("VideoCodecNotSupported", "AudioCodecNotSupported")
		transcodeReasonsFromUrl("/videos/1/master.m3u8?TranscodeReasons=ContainerBitrateExceedsLimit%2CVideoLevelNotSupported&x=1") shouldBe
			listOf("ContainerBitrateExceedsLimit", "VideoLevelNotSupported")
		transcodeReasonsFromUrl("/videos/1/master.m3u8?TranscodeReasons=").shouldBeEmpty()
		transcodeReasonsFromUrl("/videos/1/master.m3u8?MediaSourceId=a").shouldBeEmpty()
		transcodeReasonsFromUrl("/videos/1/stream").shouldBeEmpty()
		transcodeReasonsFromUrl(null).shouldBeEmpty()
	}

	test("the last try is without sound that needs a receiver or a decoder of its own") {
		val profile = buildDeviceProfile {
			transcodingProfile {
				type = DlnaProfileType.VIDEO
				container = "ts"
				audioCodec("aac", "ac3", "eac3", "mp3")
			}
			transcodingProfile {
				type = DlnaProfileType.VIDEO
				container = "mp4"
				audioCodec("eac3", "dts")
			}
		}
		fun codecs(options: StreamOptions) =
			createPlaybackInfoDto(movie(), options, null, profile).deviceProfile?.transcodingProfiles?.map { it.audioCodec }

		codecs(StreamOptions(allowStreamCopy = false)) shouldBe listOf("aac,mp3", "aac")
		codecs(StreamOptions(enableDirectPlay = false)) shouldBe listOf("aac,ac3,eac3,mp3", "eac3,dts")
	}

	test("the preferred media source has the item's own id, otherwise it is the first; none for live TV") {
		val other = source(id = "0123456789abcdef0123456789abcdef")
		val own = source(id = movieId.toString().replace("-", ""))

		movie(listOf(other, own)).preferredMediaSource() shouldBe own
		movie(listOf(other)).preferredMediaSource() shouldBe other
		movie(null).preferredMediaSource().shouldBeNull()
		channel().copy(mediaSources = listOf(other)).preferredMediaSource().shouldBeNull()
	}

	test("the audio stream follows the last chosen language, otherwise the server picks") {
		val streams = source(streams = listOf(audioStream(1, "eng"), audioStream(2, "ger"), audioStream(3, "ger")))

		audioStreamIndexForLanguage(streams, "ger") shouldBe 2
		audioStreamIndexForLanguage(streams, "fre").shouldBeNull()
		audioStreamIndexForLanguage(streams, null).shouldBeNull()
		audioStreamIndexForLanguage(streams, "").shouldBeNull()
		audioStreamIndexForLanguage(null, "ger").shouldBeNull()
	}

	test("the subtitle stream to ask for follows the language chosen last like the choice when the stream starts") {
		val streams = source(
			streams = listOf(subtitleStream(2, "ger"), subtitleStream(3, "ger"), subtitleStream(4, "eng")),
			defaultSubtitleStreamIndex = 3,
		)

		subtitleStreamIndexForLanguage(streams, null).shouldBeNull()
		subtitleStreamIndexForLanguage(streams, "") shouldBe -1
		subtitleStreamIndexForLanguage(streams, "ger") shouldBe 3
		subtitleStreamIndexForLanguage(streams, "eng") shouldBe 4
		subtitleStreamIndexForLanguage(streams, "fre") shouldBe -1
		// Nothing known about the item: leave it to the server
		subtitleStreamIndexForLanguage(source(streams = null), "ger").shouldBeNull()
	}

	test("remembered languages fill in only what was not chosen for the item") {
		val source = source(streams = listOf(audioStream(1, "eng"), audioStream(2, "ger"), subtitleStream(3, "ger")))
		val languages = TrackLanguageMemory.InMemory().apply {
			audioLanguage = "ger"
			subtitleLanguage = "ger"
		}

		StreamOptions().withRememberedTracks(source, languages) shouldBe StreamOptions(audioStreamIndex = 2, subtitleStreamIndex = 3)
		StreamOptions(audioStreamIndex = 1, subtitleStreamIndex = -1).withRememberedTracks(source, languages) shouldBe
			StreamOptions(audioStreamIndex = 1, subtitleStreamIndex = -1)
		StreamOptions().withRememberedTracks(source, TrackLanguageMemory.InMemory()) shouldBe StreamOptions()
	}

	test("the tracks like the ones chosen last are asked for") {
		val source = source(
			streams = listOf(
				audioStream(1, "ger").copy(displayTitle = "German"), audioStream(2, "ger").copy(displayTitle = "Commentary"),
				subtitleStream(3, "ger").copy(displayTitle = "German (Forced)", isForced = true), subtitleStream(4, "ger").copy(displayTitle = "German"),
			),
			defaultSubtitleStreamIndex = 3,
		)
		val languages = TrackLanguageMemory.InMemory().apply {
			audioLanguage = "ger"
			audioTrait = TrackTrait("Commentary")
			subtitleLanguage = "ger"
			subtitleTrait = TrackTrait("German")
		}
		StreamOptions().withRememberedTracks(source, languages) shouldBe StreamOptions(audioStreamIndex = 2, subtitleStreamIndex = 4)

		// A chosen track without a language that this item does not have: the server picks
		languages.audioLanguage = null
		StreamOptions().withRememberedTracks(source, languages).audioStreamIndex.shouldBeNull()
	}

	test("the server draws the subtitles it can't deliver, or all of a transcode with the setting") {
		fun burned(delivery: SubtitleDeliveryMethod?, burnIn: Boolean, method: MediaConversionMethod, requested: Int? = 3) =
			burnedInSubtitleIndex(source(streams = listOf(subtitleStream(3, "ger", delivery))), requested, burnIn, method)

		burned(SubtitleDeliveryMethod.ENCODE, false, MediaConversionMethod.Transcode) shouldBe 3
		burned(SubtitleDeliveryMethod.HLS, false, MediaConversionMethod.Transcode).shouldBeNull()
		burned(SubtitleDeliveryMethod.HLS, true, MediaConversionMethod.Transcode) shouldBe 3
		burned(SubtitleDeliveryMethod.EXTERNAL, true, MediaConversionMethod.Remux).shouldBeNull()
		burned(SubtitleDeliveryMethod.DROP, true, MediaConversionMethod.Transcode).shouldBeNull()
		burned(SubtitleDeliveryMethod.ENCODE, true, MediaConversionMethod.None).shouldBeNull()
		burned(SubtitleDeliveryMethod.ENCODE, true, MediaConversionMethod.Transcode, requested = -1).shouldBeNull()
	}

	test("video stream options come from the settings and the item") {
		videoStreamOptions(
			item = movie(),
			startTicks = 600_000_000,
			transcodePolicy = TranscodePolicy.NEVER,
			liveDirect = false,
			burnInSubtitles = true,
		) shouldBe StreamOptions(
			startTicks = 600_000_000,
			burnInSubtitles = true,
			transcodePolicy = TranscodePolicy.NEVER,
			liveDirect = false,
		)
	}

	test("video stream options start at the beginning without a position and on live TV") {
		videoStreamOptions(movie(), 0, TranscodePolicy.AUTO, true, false).startTicks.shouldBeNull()
		videoStreamOptions(movie(), null, TranscodePolicy.AUTO, true, false).startTicks.shouldBeNull()
		videoStreamOptions(channel(), 600_000_000, TranscodePolicy.AUTO, true, false).startTicks.shouldBeNull()
	}
})
