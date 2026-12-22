package org.jellyfin.playback.jellyfin.mediastream

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamContainer
import org.jellyfin.playback.core.mediastream.MediaStreamReleaseReason
import org.jellyfin.playback.core.mediastream.MediaStreamReleaser
import org.jellyfin.playback.core.mediastream.MediaStreamResolver
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.isVideoPlayback
import org.jellyfin.playback.jellyfin.queue.mediaSourceId
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.playback.jellyfin.track.SUBTITLES_OFF
import org.jellyfin.playback.jellyfin.track.TrackLanguageMemory
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.audioApi
import org.jellyfin.sdk.api.client.extensions.hlsSegmentApi
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlaybackErrorCode
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.PlaybackInfoResponse
import org.jellyfin.sdk.model.api.PlaybackStopInfo
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import timber.log.Timber
import java.util.UUID

/**
 * The server refused the PlaybackInfo request for [itemId] with [errorCode] (not allowed, no compatible stream, rate limit).
 */
class PlaybackInfoException(
	val itemId: UUID,
	val errorCode: PlaybackErrorCode,
) : IllegalStateException("Failed to get media info for item $itemId: $errorCode")

/** The server knows [itemId] but has no file for it (a missing episode). Nothing was requested. */
class MissingItemException(val itemId: UUID) : IllegalStateException("Item $itemId has no file")

/**
 * Resolves the stream of a Jellyfin item with the [org.jellyfin.playback.jellyfin.queue.StreamOptions] of its queue entry (see
 * [createPlaybackInfoDto]), and frees what a stream holds on the server when it is dropped (open live stream, running transcode).
 */
class JellyfinMediaStreamResolver internal constructor(
	private val api: ApiClient,
	private val deviceProfileBuilder: () -> DeviceProfile,
	// The server calls, replaceable so the resolver can run in JVM tests
	private val requestPlaybackInfo: suspend (itemId: UUID, request: PlaybackInfoDto) -> PlaybackInfoResponse,
	private val sendPlaybackStopped: suspend (info: PlaybackStopInfo) -> Unit,
	private val stopEncodingProcess: suspend (playSessionId: String) -> Unit,
	private val ioDispatcher: CoroutineDispatcher,
	private val languages: TrackLanguageMemory = TrackLanguageMemory.InMemory(),
) : MediaStreamResolver, MediaStreamReleaser {
	constructor(
		api: ApiClient,
		deviceProfileBuilder: () -> DeviceProfile,
		languages: TrackLanguageMemory = TrackLanguageMemory.InMemory(),
	) : this(
		api = api,
		deviceProfileBuilder = deviceProfileBuilder,
		requestPlaybackInfo = { itemId, request -> api.mediaInfoApi.getPostedPlaybackInfo(itemId, request).content },
		sendPlaybackStopped = { info -> api.playStateApi.reportPlaybackStopped(info) },
		stopEncodingProcess = { playSessionId -> api.hlsSegmentApi.stopEncodingProcess(api.deviceInfo.id, playSessionId) },
		ioDispatcher = Dispatchers.IO,
		languages = languages,
	)

	companion object {
		private val supportedMediaTypes = arrayOf(MediaType.VIDEO, MediaType.AUDIO)
	}

	override suspend fun getStream(queueEntry: QueueEntry): PlayableMediaStream? {
		val baseItem = queueEntry.baseItem
		if (baseItem == null || !supportedMediaTypes.contains(baseItem.mediaType)) return null

		if (queueEntry.isVideoPlayback && baseItem.locationType == LocationType.VIRTUAL) throw MissingItemException(baseItem.id)

		val options = when {
			queueEntry.isVideoPlayback -> queueEntry.streamOptions?.withRememberedTracks(
				source = baseItem.mediaSources?.firstOrNull { it.id != null && it.id == queueEntry.mediaSourceId }
					?: baseItem.preferredMediaSource(),
				languages = languages,
			)

			else -> queueEntry.streamOptions
		}
		return requestStream(queueEntry, baseItem, options)
	}

	/** [skippedSubtitle]: subtitles an earlier request failed with, this one goes without them. */
	private suspend fun requestStream(
		queueEntry: QueueEntry,
		baseItem: BaseItemDto,
		options: StreamOptions?,
		skippedSubtitle: Int? = null,
	): PlayableMediaStream? {
		val request = createPlaybackInfoDto(baseItem, options, queueEntry.mediaSourceId, deviceProfileBuilder())
		val response = requestPlaybackInfo(baseItem.id, request)
		response.errorCode?.let { errorCode -> throw PlaybackInfoException(baseItem.id, errorCode) }

		val mediaSource = requireNotNull(selectMediaSource(response.mediaSources, request.mediaSourceId)) {
			"Failed to get media info for item ${baseItem.id} source ${request.mediaSourceId}: media source missing in response"
		}
		val mediaInfo = MediaInfo(playSessionId = response.playSessionId.orEmpty(), mediaSource = mediaSource)

		val conversionMethod = chooseConversionMethod(mediaSource, request)
		if (conversionMethod == null) {
			// No compatible stream: nothing will play it, so close a live stream the request opened
			mediaSource.liveStreamId?.let { reportStopped(baseItem.id, mediaInfo.playSessionId, mediaSource) }

			// If drawing the subtitles doesn't work (e.g. no permission to transcode), go without them, like the legacy player
			val subtitle = mediaSource.mediaStreams?.firstOrNull {
				it.type == MediaStreamType.SUBTITLE && it.index == (request.subtitleStreamIndex ?: mediaSource.defaultSubtitleStreamIndex)
			}
			if (options != null && skippedSubtitle == null && subtitle?.deliveryMethod == SubtitleDeliveryMethod.ENCODE) {
				Timber.i("No stream with subtitles ${subtitle.index} in the picture, trying without")
				return requestStream(queueEntry, baseItem, options.copy(subtitleStreamIndex = SUBTITLES_OFF), subtitle.index)
			}

			// "Never transcode" and the device can't play the original: say so instead of a generic error
			if (request.enableTranscoding == false) throw PlaybackInfoException(baseItem.id, PlaybackErrorCode.NO_COMPATIBLE_STREAM)
			return null
		}

		return mediaInfo.toStream(
			queueEntry = queueEntry,
			conversionMethod = conversionMethod,
			request = request,
			// Tells the track selection that this one was tried
			subtitleIndex = skippedSubtitle ?: request.subtitleStreamIndex ?: mediaSource.defaultSubtitleStreamIndex,
			url = when (conversionMethod) {
				MediaConversionMethod.None -> mediaSource.remoteDirectPlayUrl ?: getDirectPlayUrl(baseItem, mediaSource)
				// Remux (direct stream) and transcode
				else -> api.createUrl(requireNotNull(mediaSource.transcodingUrl), ignorePathParameters = true)
			},
		)
	}

	private fun getDirectPlayUrl(baseItem: BaseItemDto, mediaSource: MediaSourceInfo) = when (baseItem.mediaType) {
		MediaType.AUDIO -> api.audioApi.getAudioStreamUrl(
			itemId = baseItem.id,
			container = mediaSource.container,
			mediaSourceId = mediaSource.id,
			static = true,
			tag = mediaSource.eTag,
			liveStreamId = mediaSource.liveStreamId,
		)

		else -> api.videosApi.getVideoStreamUrl(
			itemId = baseItem.id,
			container = mediaSource.container,
			mediaSourceId = mediaSource.id,
			static = true,
			tag = mediaSource.eTag,
			liveStreamId = mediaSource.liveStreamId,
		)
	}

	override suspend fun releaseStream(stream: PlayableMediaStream, reason: MediaStreamReleaseReason) {
		when (reason) {
			// A late answer: a live stream it opened stays open until a stop is reported (legacy isStaleResponse)
			MediaStreamReleaseReason.STALE -> if (stream.liveStreamId != null) {
				val itemId = stream.queueEntry.baseItem?.id ?: return
				reportStopped(itemId, stream.identifier, liveStreamId = stream.liveStreamId, mediaSourceId = stream.mediaSourceId)
			}

			// Resolved again: stop the old transcode first (legacy changeVideoStream). The server ends a forgotten one itself
			MediaStreamReleaseReason.REFRESH -> if (stream.conversionMethod != MediaConversionMethod.None) {
				stopEncoding(stream.identifier)
			}
		}
	}

	private suspend fun reportStopped(itemId: UUID, playSessionId: String, mediaSource: MediaSourceInfo) =
		reportStopped(itemId, playSessionId, liveStreamId = mediaSource.liveStreamId, mediaSourceId = mediaSource.id)

	private suspend fun reportStopped(itemId: UUID, playSessionId: String, liveStreamId: String?, mediaSourceId: String?) {
		Timber.i("Closing live stream $liveStreamId of $itemId")
		bestEffort("close live stream $liveStreamId") {
			sendPlaybackStopped(
				PlaybackStopInfo(
					itemId = itemId,
					playSessionId = playSessionId.ifEmpty { null },
					liveStreamId = liveStreamId,
					mediaSourceId = mediaSourceId,
					positionTicks = 0,
					failed = false,
				)
			)
		}
	}

	private suspend fun stopEncoding(playSessionId: String) {
		if (playSessionId.isEmpty()) return
		bestEffort("stop the transcode of $playSessionId") {
			stopEncodingProcess(playSessionId)
		}
	}

	private suspend fun bestEffort(what: String, block: suspend () -> Unit) {
		try {
			withContext(ioDispatcher) { block() }
		} catch (err: CancellationException) {
			throw err
		} catch (err: Exception) {
			Timber.w(err, "Unable to $what")
		}
	}

	private fun MediaInfo.toStream(
		queueEntry: QueueEntry,
		conversionMethod: MediaConversionMethod,
		request: PlaybackInfoDto,
		subtitleIndex: Int?,
		url: String,
	) = PlayableMediaStream(
		identifier = playSessionId,
		conversionMethod = conversionMethod,
		// Remote and live sources may lack a container or codecs: they still play, only the support report knows less
		container = MediaStreamContainer(format = mediaSource.container ?: mediaSource.transcodingContainer.orEmpty()),
		tracks = mediaSource.mediaStreams.orEmpty().toTracks { path -> api.createUrl(path, ignorePathParameters = true) },
		queueEntry = queueEntry,
		url = url,
		transcodeReasons = when (conversionMethod) {
			MediaConversionMethod.Transcode -> transcodeReasonsFromUrl(mediaSource.transcodingUrl)
			else -> emptyList()
		},
		liveStreamId = mediaSource.liveStreamId,
		mediaSourceId = mediaSource.id,
		audioIndex = request.audioStreamIndex
			?: mediaSource.defaultAudioStreamIndex
			?: mediaSource.mediaStreams?.firstOrNull { it.type == MediaStreamType.AUDIO }?.index,
		subtitleIndex = subtitleIndex?.takeIf { it >= 0 },
		burnedInSubtitleIndex = burnedInSubtitleIndex(
			source = mediaSource,
			requested = request.subtitleStreamIndex,
			burnIn = request.alwaysBurnInSubtitleWhenTranscoding == true,
			conversionMethod = conversionMethod,
		),
	)
}
