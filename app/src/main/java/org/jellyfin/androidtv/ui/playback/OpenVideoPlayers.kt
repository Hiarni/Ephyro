package org.jellyfin.androidtv.ui.playback

/** Counts the open screens of the video player: while one replaces another there are two for a moment. Main thread only. */
class OpenVideoPlayers {
	private var count = 0

	/** A video player is on the screen: another video takes its place there. */
	val any get() = count > 0

	fun opened() {
		count++
	}

	fun closed() {
		count--
	}
}
