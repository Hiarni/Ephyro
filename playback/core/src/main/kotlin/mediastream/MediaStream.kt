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
	/** Index of the audio track the server prepared: the requested one, otherwise its default. A transcode has only this one. */
	val audioIndex: Int? = null,
	/** Index of the subtitle track the server took into account: the requested one, otherwise its default. Null for none. */
	val subtitleIndex: Int? = null,
	/** Index of the subtitle track that is part of the picture and can't be turned off by the player, null for none. */
	val burnedInSubtitleIndex: Int? = null,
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
	/** Number of the track on the server, by which it is selected. */
	val index: Int = -1,
	/** What to show the user. */
	val title: String? = null,
	val language: String? = null,
	/** Number of the track in the played file, null when it is not in there (a separate file). */
	val containerIndex: Int? = null,
) : MediaStreamTrack

data class MediaStreamVideoTrack(
	override val codec: String,
	val bitrate: Int,
	val width: Int,
	val height: Int,
	val videoRange: String?,
) : MediaStreamTrack

data class MediaStreamSubtitleTrack(
	override val codec: String,
	/** Number of the track on the server, by which it is selected. */
	val index: Int,
	/** What to show the user. */
	val title: String? = null,
	val language: String? = null,
	val isDefault: Boolean = false,
	val isForced: Boolean = false,
	val delivery: SubtitleDelivery,
) : MediaStreamTrack

/** How a subtitle track gets to the player. */
sealed interface SubtitleDelivery {
	/** The [position]th subtitle track of the played stream (file or HLS playlist), from 0. */
	data class Embedded(val position: Int) : SubtitleDelivery

	/** A file of its own at [url], added to the played stream. */
	data class External(val url: String) : SubtitleDelivery {
		// Tracks end up in log messages: the url carries the access token
		override fun toString(): String = "External"
	}

	/** Not playable on its own, only as part of the picture of a transcode. */
	data object BurnIn : SubtitleDelivery

	/** Not available. */
	data object None : SubtitleDelivery
}
