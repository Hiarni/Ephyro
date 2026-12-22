package org.jellyfin.androidtv.ui.playback.rewrite

import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaType

/**
 * Whether the new player plays [item] on the music path, where it keeps the behavior it had before the rewrite: intros skipped
 * whatever the preferences say, no sleep timer, no refresh markers, no "still watching" count. Music always plays there, also with
 * the new video player switched off. PlaybackLauncher sends a whole list to the music path once any item in it is audio, so a mixed
 * list brings videos along; with the new video player switched off they belong to the music path too, as nothing else plays videos
 * in the new player then.
 */
fun isMusicPath(item: BaseItemDto?, newVideoPlayerEnabled: Boolean): Boolean =
	item?.mediaType == MediaType.AUDIO || !newVideoPlayerEnabled

/**
 * [isMusicPath] with the switch for the new video player read again on each call, so a changed setting applies to the next item.
 */
fun UserPreferences.musicPathRule(): (BaseItemDto?) -> Boolean =
	{ item -> isMusicPath(item, this[UserPreferences.playbackRewriteVideoEnabled]) }

/**
 * Whether the new player runs night mode for the videos of a session. It applies night mode to videos only; with the new video player
 * switched off every video it plays came along in a mixed music list, and the music path never had night mode.
 */
fun newPlayerNightMode(nightModeEnabled: Boolean, newVideoPlayerEnabled: Boolean): Boolean = nightModeEnabled && newVideoPlayerEnabled
