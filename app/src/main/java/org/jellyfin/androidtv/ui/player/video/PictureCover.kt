package org.jellyfin.androidtv.ui.player.video

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot

/** What of the controls lies on the lower part of the picture: the subtitles keep clear of it. */
@Stable
class PictureCover {
	private val tops = mutableStateMapOf<Any, Float>()

	/** Where the highest of it begins, in pixels from the top of the screen. */
	val top: Float get() = tops.values.minOrNull() ?: Float.POSITIVE_INFINITY

	/** For what covers the picture down to its end, as long as it is there. */
	@Composable
	fun modifier(): Modifier {
		val key = remember { Any() }
		DisposableEffect(key) { onDispose { tops.remove(key) } }
		return Modifier.onGloballyPositioned { tops[key] = it.positionInRoot().y }
	}
}
