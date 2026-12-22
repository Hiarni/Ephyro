package org.jellyfin.androidtv.ui.playback

/**
 * List of various states that we can be in
 */
enum class PlaybackState {
	PLAYING,
	PAUSED,
	BUFFERING,
	IDLE,
	SEEKING,
	UNDEFINED,
	ERROR,
}
