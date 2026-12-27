package org.jellyfin.playback.media3.session

import androidx.media3.common.C
import androidx.media3.common.Player
import org.jellyfin.playback.core.queue.Queue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * What a seek of the media session does (headset, voice assistant, remote app). Next and previous only move through the queue:
 * the new entry starts where it is meant to, and without one the current entry goes on. Seeking to 0 as well would restart it and
 * lose the place of the user in a movie.
 */
internal suspend fun Queue.handleSessionSeek(
	mediaItemIndex: Int,
	positionMs: Long,
	seekCommand: Int,
	seek: (Duration) -> Unit,
) {
	when (seekCommand) {
		Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
		Player.COMMAND_SEEK_TO_PREVIOUS -> previous()

		Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
		Player.COMMAND_SEEK_TO_NEXT -> next()

		// Without an index there is nothing to do
		else -> if (mediaItemIndex != C.INDEX_UNSET) seek(if (positionMs == C.TIME_UNSET) Duration.ZERO else positionMs.milliseconds)
	}
}
