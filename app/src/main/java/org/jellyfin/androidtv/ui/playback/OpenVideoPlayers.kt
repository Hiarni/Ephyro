package org.jellyfin.androidtv.ui.playback

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Counts the open screens of the video player: while one replaces another there are two for a moment. Main thread only. */
class OpenVideoPlayers {
	private val count = MutableStateFlow(0)

	/** The app of an external player is open for us: the user comes back, nobody left. */
	var external = false

	/** A video player is on the screen: another video takes its place there. */
	val any get() = count.value > 0

	/** [any], with every change. */
	val anyChanges: Flow<Boolean> = count.map { it > 0 }.distinctUntilChanged()

	fun opened() {
		count.value++
	}

	fun closed() {
		count.value--
	}
}
