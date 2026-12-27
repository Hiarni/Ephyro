package org.jellyfin.playback.jellyfin.queue

import org.jellyfin.playback.core.element.ElementKey
import org.jellyfin.playback.core.element.element
import org.jellyfin.playback.core.element.elementFlow
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.sdk.model.api.MediaType

/**
 * Which ways of playing a file the server may offer, from the app's transcode setting. Live TV ignores it: the server always
 * streams a channel.
 */
enum class TranscodePolicy {
	/** Direct play, direct stream and transcoding, the server picks. */
	AUTO,

	/** Never transcode: a file the device cannot play directly is not played. */
	NEVER,

	/** Always transcode: no direct play and no direct stream. */
	ALWAYS,
}

/**
 * What the player asks the server for when it requests the stream of one entry, like the legacy player's video options.
 */
data class StreamOptions(
	/** Start position in ticks, so a transcode starts there. Null or 0 starts at the beginning; ignored for live TV. */
	val startTicks: Long? = null,
	/** Bitrate cap in bit/s for this entry, null leaves the cap of the device profile. */
	val maxStreamingBitrate: Int? = null,
	/** Jellyfin index of the audio stream, null (or negative) lets the server pick its default. */
	val audioStreamIndex: Int? = null,
	/** Jellyfin index of the subtitle stream, -1 for none, null lets the server pick its default. */
	val subtitleStreamIndex: Int? = null,
	/** Burn the chosen subtitle into the picture when the server transcodes. */
	val burnInSubtitles: Boolean = false,
	val transcodePolicy: TranscodePolicy = TranscodePolicy.AUTO,
	/** Live TV may play directly (pref_live_direct); off, the server always streams the channel. */
	val liveDirect: Boolean = true,
	/** False after the player failed with direct play, see PlaybackErrorPolicy. */
	val enableDirectPlay: Boolean = true,
	/** False after the player failed with direct stream (remux) too. */
	val enableDirectStream: Boolean = true,
	/** False after that too: a transcode may keep the original picture and sound otherwise, and fail the same way. */
	val allowStreamCopy: Boolean = true,
)

private val streamOptionsKey = ElementKey<StreamOptions>("StreamOptions")

/**
 * Get or set the [StreamOptions] used when the stream of this [QueueEntry] is requested. Without options an entry is requested
 * with everything allowed and without start position or tracks (the behavior for music), see createPlaybackInfoDto.
 */
var QueueEntry.streamOptions by element(streamOptionsKey)

/**
 * Get the flow of [streamOptions].
 * @see streamOptions
 */
val QueueEntry.streamOptionsFlow by elementFlow(streamOptionsKey)

/**
 * Whether the video player started this entry: only it gives its entries [streamOptions]. Everything else (music, and videos a mixed
 * music list brings along) keeps the plain behavior: no retries, no messages, no track choice.
 */
val QueueEntry.isVideoPlayback: Boolean
	get() = streamOptions != null && baseItem?.mediaType != MediaType.AUDIO
