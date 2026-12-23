package org.jellyfin.androidtv.ui.playback

class PlaybackControllerContainer {
	var playbackController: PlaybackController? = null

	/** The open screens of the new player: while one replaces another there are two for a moment. */
	var openPlayers = 0

	/** A video player is on the screen: another video takes its place there. */
	val hasPlayer get() = openPlayers > 0 || playbackController?.hasFragment() == true
}
