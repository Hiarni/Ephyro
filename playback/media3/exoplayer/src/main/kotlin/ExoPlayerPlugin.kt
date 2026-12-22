package org.jellyfin.playback.media3.exoplayer

import android.content.Context
import org.jellyfin.playback.core.plugin.PlaybackPlugin
import org.jellyfin.playback.core.plugin.playbackPlugin

/** ExoPlayer backend with fixed [exoPlayerOptions]. */
fun exoPlayerPlugin(
	androidContext: Context,
	exoPlayerOptions: ExoPlayerOptions = ExoPlayerOptions(),
): PlaybackPlugin = exoPlayerPlugin(androidContext) { exoPlayerOptions }

/**
 * ExoPlayer backend that reads [options] again whenever a playback session starts (the first played item after a stop
 * or after the player was built), so changed settings apply without restarting the app. A preload never starts a session.
 */
fun exoPlayerPlugin(
	context: Context,
	options: () -> ExoPlayerOptions,
): PlaybackPlugin = playbackPlugin {
	provide(ExoPlayerBackend(context, options))
}
