package org.jellyfin.playback.jellyfin.mediastream

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.kotest.matchers.string.shouldStartWith
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamSubtitleTrack
import org.jellyfin.playback.core.mediastream.SubtitleDelivery
import org.jellyfin.playback.jellyfin.track.TrackLanguageMemory
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.jellyfin.playback.core.mediastream.MediaStreamReleaseReason
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.TranscodePolicy
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.mediaSourceId
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.HttpClientOptions
import org.jellyfin.sdk.api.client.HttpMethod
import org.jellyfin.sdk.api.client.RawResponse
import org.jellyfin.sdk.api.sockets.SocketApi
import org.jellyfin.sdk.model.ClientInfo
import org.jellyfin.sdk.model.DeviceInfo
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaProtocol
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlaybackErrorCode
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.PlaybackInfoResponse
import org.jellyfin.sdk.model.api.PlaybackStopInfo

/** Builds urls like the real client; every request it would send fails the test (the resolver gets its server calls injected). */
private class FakeApiClient : ApiClient() {
	override val baseUrl: String = "https://demo.test"
	override val accessToken: String = "token"
	override val clientInfo = ClientInfo(name = "Ephyro", version = "1.0")
	override val deviceInfo = DeviceInfo(id = "device-1", name = "TV")
	override val httpClientOptions = HttpClientOptions()

	override fun update(baseUrl: String?, accessToken: String?, clientInfo: ClientInfo, deviceInfo: DeviceInfo) = Unit

	override suspend fun request(
		method: HttpMethod,
		pathTemplate: String,
		pathParameters: Map<String, Any?>,
		queryParameters: Map<String, Any?>,
		requestBody: Any?,
	): RawResponse = error("Unexpected request $method $pathTemplate")

	override val webSocket: SocketApi get() = error("No socket in tests")
}

/** A resolver that answers every PlaybackInfo request with [response] and records what it sends to the server. */
private class Server(
	val response: PlaybackInfoResponse,
	languages: TrackLanguageMemory = TrackLanguageMemory.InMemory(),
	/** Answers after the first one. */
	val laterResponse: PlaybackInfoResponse = response,
) {
	val requests = mutableListOf<PlaybackInfoDto>()
	val stops = mutableListOf<PlaybackStopInfo>()
	val stoppedEncodings = mutableListOf<String>()
	val resolver = JellyfinMediaStreamResolver(
		api = FakeApiClient(),
		deviceProfileBuilder = { mockk() },
		requestPlaybackInfo = { _, request -> requests += request; if (requests.size == 1) response else laterResponse },
		sendPlaybackStopped = { info -> stops += info },
		stopEncodingProcess = { playSessionId -> stoppedEncodings += playSessionId },
		ioDispatcher = Dispatchers.Unconfined,
		languages = languages,
	)
}

private fun response(vararg sources: MediaSourceInfo, errorCode: PlaybackErrorCode? = null) =
	PlaybackInfoResponse(mediaSources = sources.toList(), playSessionId = "session-1", errorCode = errorCode)

private fun entry(item: BaseItemDto, options: StreamOptions? = StreamOptions()) = QueueEntry().apply {
	baseItem = item
	streamOptions = options
}

private const val TRANSCODE_URL =
	"/videos/6f1d1c2a/master.m3u8?MediaSourceId=a&TranscodeReasons=VideoCodecNotSupported,AudioCodecNotSupported"

class JellyfinMediaStreamResolverTests : FunSpec({
	test("direct play of a file streams it statically through the server") {
		val server = Server(response(source(liveStreamId = null)))

		val stream = server.resolver.getStream(entry(movie())).shouldNotBeNull()

		stream.conversionMethod shouldBe MediaConversionMethod.None
		stream.url shouldStartWith "https://demo.test/Videos/$movieId/stream"
		stream.url shouldContain "static=true"
		stream.identifier shouldBe "session-1"
		stream.mediaSourceId shouldBe "6f1d1c2a3b4c4d5e8f90a1b2c3d4e5f6"
		stream.transcodeReasons.shouldBeEmpty()
		stream.liveStreamId.shouldBeNull()
		stream.container.format shouldBe "mkv"
	}

	test("direct play of a song uses the audio stream") {
		val server = Server(response(source(container = "flac")))

		val stream = server.resolver.getStream(entry(song(), options = null)).shouldNotBeNull()

		stream.url shouldStartWith "https://demo.test/Audio/$movieId/stream"
	}

	test("a strm or remote HTTP source plays from its own address") {
		val server = Server(
			response(source(protocol = MediaProtocol.HTTP, isRemote = true, path = "https://cdn.test/movie.mp4", container = null))
		)

		val stream = server.resolver.getStream(entry(movie())).shouldNotBeNull()

		stream.conversionMethod shouldBe MediaConversionMethod.None
		stream.url shouldBe "https://cdn.test/movie.mp4"
		stream.container.format shouldBe ""
	}

	test("remux plays the server's direct stream url") {
		val server = Server(response(source(directPlay = false, transcodingUrl = "/videos/6f1d1c2a/master.m3u8?MediaSourceId=a")))

		val stream = server.resolver.getStream(entry(movie())).shouldNotBeNull()

		stream.conversionMethod shouldBe MediaConversionMethod.Remux
		stream.url shouldBe "https://demo.test/videos/6f1d1c2a/master.m3u8?MediaSourceId=a"
		stream.transcodeReasons.shouldBeEmpty()
	}

	test("a transcode keeps the server's reasons") {
		val server = Server(response(source(directPlay = false, directStream = false, transcodingUrl = TRANSCODE_URL)))

		val stream = server.resolver.getStream(entry(movie())).shouldNotBeNull()

		stream.conversionMethod shouldBe MediaConversionMethod.Transcode
		stream.url shouldBe "https://demo.test$TRANSCODE_URL"
		stream.transcodeReasons shouldBe listOf("VideoCodecNotSupported", "AudioCodecNotSupported")
	}

	test("the options of the entry go into the request") {
		val server = Server(response(source()))
		val queueEntry = entry(movie(), StreamOptions(startTicks = 1234, audioStreamIndex = 2, transcodePolicy = TranscodePolicy.NEVER))
		queueEntry.mediaSourceId = "6f1d1c2a3b4c4d5e8f90a1b2c3d4e5f6"

		server.resolver.getStream(queueEntry)

		val request = server.requests.single()
		request.startTimeTicks shouldBe 1234
		request.audioStreamIndex shouldBe 2
		request.enableTranscoding shouldBe false
		request.mediaSourceId shouldBe "6f1d1c2a3b4c4d5e8f90a1b2c3d4e5f6"
	}

	test("with always, a direct play the server still offers is transcoded") {
		val server = Server(response(source(transcodingUrl = TRANSCODE_URL)))

		val stream = server.resolver.getStream(entry(movie(), StreamOptions(transcodePolicy = TranscodePolicy.ALWAYS))).shouldNotBeNull()

		stream.conversionMethod shouldBe MediaConversionMethod.Transcode
	}

	test("an error code of the server fails with that code") {
		val server = Server(response(errorCode = PlaybackErrorCode.NO_COMPATIBLE_STREAM))

		val error = shouldThrow<PlaybackInfoException> { server.resolver.getStream(entry(movie())) }

		error.errorCode shouldBe PlaybackErrorCode.NO_COMPATIBLE_STREAM
		error.itemId shouldBe movieId
	}

	test("a live TV channel keeps its live stream id") {
		val server = Server(
			response(source(protocol = MediaProtocol.HTTP, container = "ts", liveStreamId = "live-1"))
		)

		val stream = server.resolver.getStream(entry(channel())).shouldNotBeNull()

		stream.liveStreamId shouldBe "live-1"
		stream.url shouldContain "liveStreamId=live-1"
		server.requests.single().autoOpenLiveStream shouldBe true
	}

	test("the languages chosen last go into the request of a video, not of music") {
		val languages = TrackLanguageMemory.InMemory().apply {
			audioLanguage = "ger"
			subtitleLanguage = ""
		}
		val streams = listOf(audioStream(1, "eng"), audioStream(2, "ger"), subtitleStream(3, "ger"))
		val server = Server(response(source(streams = streams)), languages)

		val stream = server.resolver.getStream(entry(movie(listOf(source(streams = streams))))).shouldNotBeNull()
		server.requests.last().audioStreamIndex shouldBe 2
		server.requests.last().subtitleStreamIndex shouldBe -1
		stream.audioIndex shouldBe 2
		stream.subtitleIndex.shouldBeNull()

		server.resolver.getStream(entry(song(), options = null))
		server.requests.last().audioStreamIndex.shouldBeNull()
		server.requests.last().subtitleStreamIndex.shouldBeNull()
	}

	test("without a stream that has the subtitles in the picture it plays without them and remembers which failed") {
		val streams = listOf(subtitleStream(3, "ger", SubtitleDeliveryMethod.ENCODE))
		val server = Server(
			response(source(directPlay = false, directStream = false, streams = streams, defaultSubtitleStreamIndex = 3)),
			laterResponse = response(source(streams = streams, defaultSubtitleStreamIndex = 3)),
		)

		val stream = server.resolver.getStream(entry(movie())).shouldNotBeNull()

		server.requests.map { it.subtitleStreamIndex } shouldBe listOf(null, -1)
		stream.conversionMethod shouldBe MediaConversionMethod.None
		stream.subtitleIndex shouldBe 3
		stream.burnedInSubtitleIndex.shouldBeNull()
	}

	test("separate subtitle files get a full url that never shows up in logs") {
		val file = subtitleStream(0, "ger", SubtitleDeliveryMethod.EXTERNAL, isExternal = true, deliveryUrl = "/sub/0.vtt?ApiKey=secret")
		val server = Server(response(source(streams = listOf(file))))

		val stream = server.resolver.getStream(entry(movie())).shouldNotBeNull()

		val track = stream.tracks.single() as MediaStreamSubtitleTrack
		track.delivery shouldBe SubtitleDelivery.External("https://demo.test/sub/0.vtt?ApiKey=secret")
		"$track $stream" shouldNotContain "secret"
	}

	test("a missing episode is told apart without asking the server, music keeps asking") {
		val server = Server(response(source()))
		val missing = movie().copy(locationType = LocationType.VIRTUAL)

		shouldThrow<MissingItemException> { server.resolver.getStream(entry(missing)) }
		server.requests.shouldBeEmpty()
		server.resolver.getStream(entry(missing, options = null)).shouldNotBeNull()
	}

	test("never transcode and nothing plays directly is reported as no compatible stream") {
		val server = Server(response(source(directPlay = false, directStream = false, transcodingUrl = TRANSCODE_URL)))

		val error = shouldThrow<PlaybackInfoException> {
			server.resolver.getStream(entry(movie(), StreamOptions(transcodePolicy = TranscodePolicy.NEVER)))
		}
		error.errorCode shouldBe PlaybackErrorCode.NO_COMPATIBLE_STREAM
	}

	test("no compatible stream closes a live stream the request opened") {
		val server = Server(response(source(directPlay = false, liveStreamId = "live-1")))

		server.resolver.getStream(entry(channel())).shouldBeNull()

		val stop = server.stops.single()
		stop.liveStreamId shouldBe "live-1"
		stop.itemId shouldBe channelId
		stop.playSessionId shouldBe "session-1"
	}

	test("a stale stream with a live stream is closed, others are left alone") {
		val server = Server(response(source(liveStreamId = "live-1")))
		val live = server.resolver.getStream(entry(channel())).shouldNotBeNull()
		val file = Server(response(source())).resolver.getStream(entry(movie())).shouldNotBeNull()

		server.resolver.releaseStream(file, MediaStreamReleaseReason.STALE)
		server.stops.shouldBeEmpty()

		server.resolver.releaseStream(live, MediaStreamReleaseReason.STALE)
		val stop = server.stops.single()
		stop.liveStreamId shouldBe "live-1"
		stop.mediaSourceId shouldBe "6f1d1c2a3b4c4d5e8f90a1b2c3d4e5f6"
		stop.playSessionId shouldBe "session-1"
		stop.itemId shouldBe channelId
		server.stoppedEncodings.shouldBeEmpty()
	}

	test("resolving again stops the old transcode, a direct play has none") {
		val server = Server(response(source(directPlay = false, directStream = false, transcodingUrl = TRANSCODE_URL)))
		val transcode: PlayableMediaStream = server.resolver.getStream(entry(movie())).shouldNotBeNull()
		val direct = Server(response(source())).resolver.getStream(entry(movie())).shouldNotBeNull()

		server.resolver.releaseStream(direct, MediaStreamReleaseReason.REFRESH)
		server.stoppedEncodings.shouldBeEmpty()

		server.resolver.releaseStream(transcode, MediaStreamReleaseReason.REFRESH)
		server.stoppedEncodings shouldBe listOf("session-1")
		server.stops.shouldBeEmpty()
	}

	test("items that are neither video nor audio are left to other resolvers") {
		val server = Server(response(source()))

		server.resolver.getStream(entry(movie().copy(mediaType = MediaType.PHOTO))).shouldBeNull()
		server.resolver.getStream(QueueEntry()).shouldBeNull()
		server.requests.shouldBeEmpty()
	}
})
