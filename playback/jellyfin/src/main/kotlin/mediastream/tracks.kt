package org.jellyfin.playback.jellyfin.mediastream

import org.jellyfin.playback.core.mediastream.MediaStreamAudioTrack
import org.jellyfin.playback.core.mediastream.MediaStreamSubtitleTrack
import org.jellyfin.playback.core.mediastream.MediaStreamTrack
import org.jellyfin.playback.core.mediastream.MediaStreamVideoTrack
import org.jellyfin.playback.core.mediastream.SubtitleDelivery
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod

/**
 * The audio, video and subtitle tracks of these streams of a media source. [createUrl] makes the full url of a separate subtitle
 * file. Audio and video without a codec are left out, subtitles never are: the player counts them too.
 */
fun List<MediaStream>.toTracks(createUrl: (path: String) -> String): List<MediaStreamTrack> = mapNotNull { stream ->
	when (stream.type) {
		MediaStreamType.AUDIO -> stream.codec?.let { codec -> getAudioTrack(stream, codec, containerIndexOf(stream)) }
		MediaStreamType.VIDEO -> stream.codec?.let { codec -> getVideoTrack(stream, codec) }
		MediaStreamType.SUBTITLE -> getSubtitleTrack(stream, subtitleDeliveryOf(stream, createUrl))

		// Ignore other track types
		MediaStreamType.EMBEDDED_IMAGE,
		MediaStreamType.DATA,
		MediaStreamType.LYRIC -> null
	}
}

/**
 * Number of [stream] in the file itself, null for one in a separate file. The server numbers separate files too, they come first
 * (legacy VideoManager.offsetStreamIndex). The player skips teletext, so what follows it moves up.
 */
private fun List<MediaStream>.containerIndexOf(stream: MediaStream): Int? {
	if (stream.isExternal) return null
	val skipped = takeWhile { it.isExternal }.size + count { it.isTeletext && it.index < stream.index }
	return (stream.index - skipped).takeIf { it >= 0 }
}

/** Teletext of a recording or channel: Media3 makes no track of it (DefaultTsPayloadReaderFactory). */
private val MediaStream.isTeletext
	get() = type == MediaStreamType.SUBTITLE && !isExternal && codec?.lowercase() in setOf("dvbtxt", "dvb_teletext")

/**
 * How [stream], a subtitle stream of this list, gets to the player. The server sends no reliable index for embedded ones, so they are
 * counted like the player lists them (legacy PlaybackController.setSubtitleIndex): from the file it exposes every subtitle track,
 * including those the server would have to draw, but no teletext; an HLS playlist has only the ones delivered in the stream.
 */
internal fun List<MediaStream>.subtitleDeliveryOf(stream: MediaStream, createUrl: (path: String) -> String): SubtitleDelivery {
	fun position(counts: (MediaStream) -> Boolean): SubtitleDelivery {
		val position = filter { it.type == MediaStreamType.SUBTITLE && counts(it) }.indexOfFirst { it.index == stream.index }
		return if (position == -1) SubtitleDelivery.None else SubtitleDelivery.Embedded(position)
	}

	return when (stream.deliveryMethod) {
		SubtitleDeliveryMethod.EMBED -> position { !it.isExternal && !it.isTeletext }
		SubtitleDeliveryMethod.HLS -> position {
			it.deliveryMethod == SubtitleDeliveryMethod.EMBED || it.deliveryMethod == SubtitleDeliveryMethod.HLS
		}

		SubtitleDeliveryMethod.EXTERNAL -> stream.deliveryUrl?.let { SubtitleDelivery.External(createUrl(it)) } ?: SubtitleDelivery.None
		SubtitleDeliveryMethod.ENCODE -> SubtitleDelivery.BurnIn
		SubtitleDeliveryMethod.DROP,
		null -> SubtitleDelivery.None
	}
}

private fun getAudioTrack(stream: MediaStream, codec: String, containerIndex: Int?) = MediaStreamAudioTrack(
	codec = codec,
	bitrate = stream.bitRate ?: 0,
	channels = stream.channels ?: 1,
	sampleRate = stream.sampleRate ?: 0,
	index = stream.index,
	title = stream.displayTitle,
	language = stream.language,
	containerIndex = containerIndex,
)

private fun getVideoTrack(stream: MediaStream, codec: String) = MediaStreamVideoTrack(
	codec = codec,
	bitrate = stream.bitRate ?: 0,
	width = stream.width ?: 0,
	height = stream.height ?: 0,
	videoRange = stream.videoRangeType.name,
)

private fun getSubtitleTrack(stream: MediaStream, delivery: SubtitleDelivery) = MediaStreamSubtitleTrack(
	codec = stream.codec.orEmpty(),
	index = stream.index,
	title = stream.displayTitle,
	language = stream.language,
	isDefault = stream.isDefault,
	isForced = stream.isForced,
	delivery = delivery,
)
