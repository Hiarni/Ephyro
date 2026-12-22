package org.jellyfin.playback.core.mediastream

import org.jellyfin.playback.core.queue.QueueEntry

interface MediaStream {
	val identifier: String
	val conversionMethod: MediaConversionMethod
	val container: MediaStreamContainer
	val tracks: Collection<MediaStreamTrack>
}

data class BasicMediaStream(
	override val identifier: String,
	override val conversionMethod: MediaConversionMethod,
	override val container: MediaStreamContainer,
	override val tracks: Collection<MediaStreamTrack>,
) : MediaStream {
	fun toPlayableMediaStream(
		queueEntry: QueueEntry,
		url: String,
	) = PlayableMediaStream(
		identifier = identifier,
		conversionMethod = conversionMethod,
		container = container,
		tracks = tracks,
		queueEntry = queueEntry,
		url = url,
	)
}

data class PlayableMediaStream(
	override val identifier: String,
	override val conversionMethod: MediaConversionMethod,
	override val container: MediaStreamContainer,
	override val tracks: Collection<MediaStreamTrack>,
	val queueEntry: QueueEntry,
	val url: String,
	/** Why the server converts this stream (its own reason names, e.g. "VideoCodecNotSupported"), empty when it does not. */
	val transcodeReasons: List<String> = emptyList(),
	/**
	 * Id of a live stream the server opened for this stream (live TV). It stays open, and keeps a tuner busy, until a stop is
	 * reported with this id, so a stream that carries one is used for one playback only.
	 */
	val liveStreamId: String? = null,
	/** Id of the media source (version) this stream plays, null when unknown. */
	val mediaSourceId: String? = null,
) : MediaStream {
	// Streams end up in log messages: the url carries the access token
	override fun toString(): String =
		"PlayableMediaStream(identifier=$identifier, conversionMethod=$conversionMethod, container=${container.format}, " +
			"liveStreamId=$liveStreamId, mediaSourceId=$mediaSourceId)"
}

/**
 * Optional for a [MediaStreamResolver]: frees what a resolved stream holds on the server, best effort.
 */
interface MediaStreamReleaser {
	/**
	 * Free what [stream] holds on the server for the given [reason]. Called on the main thread; must not throw.
	 */
	suspend fun releaseStream(stream: PlayableMediaStream, reason: MediaStreamReleaseReason)
}

enum class MediaStreamReleaseReason {
	/** The stream was resolved for an entry that is no longer current and is never played (a late answer). */
	STALE,

	/** The played stream of an entry is replaced by a newly resolved one for the same entry (e.g. different tracks). */
	REFRESH,
}

data class MediaStreamContainer(
	val format: String,
)

sealed interface MediaStreamTrack {
	val codec: String
}

data class MediaStreamAudioTrack(
	override val codec: String,
	val bitrate: Int,
	val channels: Int,
	val sampleRate: Int,
) : MediaStreamTrack

data class MediaStreamVideoTrack(
	override val codec: String,
	val bitrate: Int,
	val width: Int,
	val height: Int,
	val videoRange: String?,
) : MediaStreamTrack

// TODO: Add subtitle track
