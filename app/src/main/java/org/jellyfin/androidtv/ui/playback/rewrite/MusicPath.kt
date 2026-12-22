package org.jellyfin.androidtv.ui.playback.rewrite

import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.sdk.model.api.MediaType

/**
 * Whether the new player plays [entry] on the music path, where it keeps the behavior it had before the rewrite: intros skipped
 * whatever the preferences say, no sleep timer, no refresh markers, no "still watching" count. Music always plays there. Told by
 * the way the entry came into the queue, not by the switch for the new video player: only the video player screen gives its
 * entries stream options, the music path (RewriteMediaManager) never does. PlaybackLauncher sends a whole list to the music path
 * once any item in it is audio, so a video from a mixed list plays on the music screen, which has no ask to skip, with the switch
 * on as well as off. Without an entry (nothing playing) nothing acts either.
 */
fun isMusicPath(entry: QueueEntry?): Boolean =
	entry?.streamOptions == null || entry.baseItem?.mediaType == MediaType.AUDIO

/**
 * Whether the new player runs night mode for the videos of a session. It applies night mode to videos only; with the new video player
 * switched off every video it plays came along in a mixed music list, and the music path never had night mode.
 */
fun newPlayerNightMode(nightModeEnabled: Boolean, newVideoPlayerEnabled: Boolean): Boolean = nightModeEnabled && newVideoPlayerEnabled
