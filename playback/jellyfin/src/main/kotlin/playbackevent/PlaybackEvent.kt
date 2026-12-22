package org.jellyfin.playback.jellyfin.playbackevent

import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.mediastream.PlaybackInfoException
import org.jellyfin.sdk.model.api.PlaybackErrorCode

/**
 * Something the video player has to tell the user, see [PlaybackEventService].
 */
sealed interface PlaybackEvent {
	/** The entry this is about, the current one when the event was sent. */
	val entry: QueueEntry

	/** The player failed and tries again. [liveDirectFailed]: a live channel, from now on transcoded by the server. */
	data class Retrying(override val entry: QueueEntry, val liveDirectFailed: Boolean) : PlaybackEvent

	/** The player failed too often in a row and stays stopped. */
	data class TooManyErrors(override val entry: QueueEntry) : PlaybackEvent

	/** There is no stream to play, playback is stopped. */
	data class StreamFailed(override val entry: QueueEntry, val reason: StreamFailure) : PlaybackEvent

	/** There is no file for this item (a missing episode), playback is stopped. [hasNext]: the queue goes on after it. */
	data class ItemMissing(override val entry: QueueEntry, val hasNext: Boolean) : PlaybackEvent

	/**
	 * The server transcodes this item, sent once per item and never for live TV. [bySetting]: because the user set transcoding to
	 * always, [reasons] (the server's names) then only tell that direct play was turned off.
	 */
	data class TranscodeNotice(override val entry: QueueEntry, val reasons: List<String>, val bySetting: Boolean) : PlaybackEvent
}

/** Why the server gives no stream. */
enum class StreamFailure {
	NOT_ALLOWED,
	NO_COMPATIBLE_STREAM,
	RATE_LIMIT_EXCEEDED,

	/** Anything else: no connection, an unexpected answer. */
	UNKNOWN;

	companion object {
		fun of(error: Throwable?): StreamFailure = when ((error as? PlaybackInfoException)?.errorCode) {
			PlaybackErrorCode.NOT_ALLOWED -> NOT_ALLOWED
			PlaybackErrorCode.NO_COMPATIBLE_STREAM -> NO_COMPATIBLE_STREAM
			PlaybackErrorCode.RATE_LIMIT_EXCEEDED -> RATE_LIMIT_EXCEEDED
			null -> UNKNOWN
		}
	}
}
