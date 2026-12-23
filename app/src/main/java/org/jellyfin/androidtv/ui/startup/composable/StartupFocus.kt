package org.jellyfin.androidtv.ui.startup.composable

import android.view.KeyEvent
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent

/** Where the focus goes among the entries of a list that are known by a key. */
object ListFocusRules {
	/**
	 * The key to focus when the list changes from [before] to [now]: the one that [had] the focus as long as it is there. Taken out of
	 * the list, the focus goes to the entry that moved up into its place. With nothing focused yet it is the first; null is an empty list.
	 */
	fun <K> next(before: List<K>, now: List<K>, had: K?): K? {
		if (had == null) return now.firstOrNull()
		if (had in now) return had
		val place = before.indexOf(had)
		return if (place < 0) now.firstOrNull() else now.getOrNull(place) ?: now.lastOrNull()
	}
}

/** Keeps the focus of a page on a list of servers or users that loads, and on [fallback], a button beside it, while there is nothing. */
@Stable
class ListFocus(last: String?) {
	/** The key of the entry that had the focus last, also after coming back to the page. */
	var last by mutableStateOf(last)
		internal set

	/** Once a key was pressed the focus only moves by itself if its entry went away. */
	internal var touched = false
	internal var focused: String? = null
	internal var before = emptyList<String>()
	internal val target = FocusRequester()
	val fallback = FocusRequester()

	/** For the whole page. Only Up leaves it for the toolbar, not Right at the end of a row. */
	fun Modifier.listFocusPage(): Modifier = this
		.onPreviewKeyEvent {
			if (it.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) touched = true
			false
		}
		.focusProperties {
			onExit = {
				if (requestedFocusDirection == FocusDirection.Left || requestedFocusDirection == FocusDirection.Right) cancelFocusChange()
			}
		}
		.focusGroup()

	/** For the entry [key] of the list. */
	fun Modifier.listFocusEntry(key: String): Modifier = this
		.then(if (key == last) Modifier.focusRequester(target) else Modifier)
		.onFocusChanged {
			if (it.isFocused) {
				focused = key
				last = key
			} else if (focused == key) {
				focused = null
			}
		}
}

private val ListFocusSaver = Saver<ListFocus, String>(
	save = { it.last.orEmpty() },
	restore = { ListFocus(it.ifEmpty { null }) },
)

/** The focus of a page with a [list] of entries known by [keys]; null while they load. */
@Composable
fun rememberListFocus(keys: List<String>?, list: LazyListState): ListFocus {
	val focus = rememberSaveable(saver = ListFocusSaver) { ListFocus(null) }

	LaunchedEffect(keys) {
		val now = keys.orEmpty()
		val lost = focus.last != null && focus.last in focus.before && focus.last !in now
		val move = !focus.touched || lost
		val next = ListFocusRules.next(focus.before, now, focus.last)
		focus.before = now
		if (!move) return@LaunchedEffect

		if (next == null) {
			withFrameNanos { }
			runCatching { focus.fallback.requestFocus() }
		} else {
			focus.last = next
			list.scrollToItem(now.indexOf(next))
			withFrameNanos { }
			runCatching { focus.target.requestFocus() }
		}
	}
	return focus
}
