package org.jellyfin.androidtv.ui.playback.rewrite

import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.sdk.model.api.MediaType

/**
 * Whether [entry] plays on the music path: intros are skipped whatever the preferences say, no sleep timer, no refresh markers,
 * no "still watching" count. Music always plays there. Told by the way the entry came into the queue: only the video player
 * screen gives its entries stream options, the music path (RewriteMediaManager) never does. PlaybackLauncher sends a whole list
 * to the music path once any item in it is audio, so a video from a mixed list plays on the music screen, which has no ask to
 * skip. Without an entry (nothing playing) nothing acts either.
 */
fun isMusicPath(entry: QueueEntry?): Boolean =
	entry?.streamOptions == null || entry.baseItem?.mediaType == MediaType.AUDIO
