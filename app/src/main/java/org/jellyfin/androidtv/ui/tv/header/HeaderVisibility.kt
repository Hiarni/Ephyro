package org.jellyfin.androidtv.ui.tv.header

import androidx.compose.runtime.Composable
import org.jellyfin.androidtv.preference.constant.ClockBehavior
import org.jellyfin.androidtv.ui.base.clock.ClockSettings
import org.koin.compose.koinInject

/** Which parts of the header bar a screen shows. */
data class HeaderVisibility(
	val nowPlaying: Boolean,
	val home: Boolean,
	val clock: Boolean,
)

/**
 * The rule of the old clock corner ([org.jellyfin.androidtv.ui.ClockUserView]): the clock follows [behavior], where
 * [videoPlayer] marks the screens that count as "in video" (player, audio now playing). Those never had a home button,
 * and the now playing field would only point at the playback that is already on screen.
 */
fun headerVisibility(behavior: ClockBehavior, videoPlayer: Boolean) = HeaderVisibility(
	nowPlaying = !videoPlayer,
	home = !videoPlayer,
	clock = when (behavior) {
		ClockBehavior.ALWAYS -> true
		ClockBehavior.NEVER -> false
		ClockBehavior.IN_VIDEO -> videoPlayer
		ClockBehavior.IN_MENUS -> !videoPlayer
	},
)

/** Whether a screen shows the clock, see [headerVisibility]. A change in the settings above the screen shows at once. */
@Composable
fun showsClock(videoPlayer: Boolean = false) = headerVisibility(koinInject<ClockSettings>().behavior, videoPlayer).clock
