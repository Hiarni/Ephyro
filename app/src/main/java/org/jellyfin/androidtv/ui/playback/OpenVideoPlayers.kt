package org.jellyfin.androidtv.ui.playback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Counts the open screens of the video player: while one replaces another there are two for a moment. Main thread only. */
class OpenVideoPlayers {
	private val count = MutableStateFlow(0)

	/** The app of an external player is open for us: the user comes back, nobody left. */
	var external = false

	/** A video player is on the screen: another video takes its place there. */
	val any get() = count.value > 0

	/** The page between two videos ("next episode") is on the screen. */
	private val between = MutableStateFlow(0)

	/** Somebody is watching: a video, or the page before the next one. */
	val watching get() = any || between.value > 0

	/** [watching], with every change. */
	val watchingChanges: Flow<Boolean> = combine(count, between) { _, _ -> watching }.distinctUntilChanged()

	/** The page between two videos is on the screen as long as this is composed. */
	@Composable
	fun Between() = DisposableEffect(this) {
		between.value++
		onDispose { between.value-- }
	}

	fun opened() {
		count.value++
	}

	fun closed() {
		count.value--
	}
}
