package org.jellyfin.androidtv.ui.player.video

import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.TranscodeBehavior
import org.jellyfin.playback.jellyfin.mediastream.videoStreamOptions
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.TranscodePolicy
import org.jellyfin.sdk.model.api.BaseItemDto

/** How [item] is asked for with the settings of now. The bitrate limit is part of the device profile. */
fun UserPreferences.videoStreamOptions(
	item: BaseItemDto,
	startTicks: Long? = null,
	liveDirectAllowed: Boolean = true,
): StreamOptions = videoStreamOptions(
	item = item,
	startTicks = startTicks,
	transcodePolicy = when (this[UserPreferences.transcodeBehavior]) {
		TranscodeBehavior.AUTO -> TranscodePolicy.AUTO
		TranscodeBehavior.NEVER -> TranscodePolicy.NEVER
		TranscodeBehavior.ALWAYS -> TranscodePolicy.ALWAYS
	},
	liveDirect = this[UserPreferences.liveTvDirectPlayEnabled] && liveDirectAllowed,
	burnInSubtitles = this[UserPreferences.subtitlesBurnDuringTranscode],
)
