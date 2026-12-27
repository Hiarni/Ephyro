package org.jellyfin.androidtv.ui.tv.focus

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

/**
 * What one list remembers while its view is away (details page and back, a row scrolled out of view): the item that
 * had the focus and the scroll position. Plain fields: written when a card gets the focus and when the list leaves the
 * composition, read when a list is built or entered, never while composing cards.
 */
class FocusMemory {
	var anchor: FocusAnchor? = null
	var position: ScrollPosition = ScrollPosition()

	/** Counts up when the list has to start somewhere else although it is on the screen, see [startAt]. */
	var starts by mutableIntStateOf(0)
		private set

	/** Lets the list start with the item [anchor] in its middle; only while the list has not the focus. */
	fun startAt(anchor: FocusAnchor) {
		this.anchor = anchor
		position = ScrollPosition(anchor.index, IN_THE_MIDDLE)
		starts++
	}

	companion object {
		/** As the offset of a [ScrollPosition]: the item is to be in the middle, the list knows how far that is. */
		const val IN_THE_MIDDLE = Int.MIN_VALUE
	}

	/** Starts over (a new query): the first item, from the start. */
	fun clear() {
		anchor = null
		position = ScrollPosition()
	}

	/**
	 * Saves the scroll position of the list with the items [keys], and the remembered item's index in that list: the
	 * anchor's index is written only when an item gets the focus, while a lazy list keeps its first visible item by key
	 * when items arrive in front of it. Both then describe the same state of the list for [initialPosition].
	 */
	fun savePosition(position: ScrollPosition, keys: AnchorKeys) {
		this.position = position
		val anchor = anchor ?: return
		val index = FocusAnchors.indexOf(keys, anchor.key, anchor.index)
		if (index >= 0 && index != anchor.index) this.anchor = anchor.copy(index = index)
	}

	/**
	 * The scroll position for a new state of the list: the saved one, moved along by as many items as the remembered
	 * item moved meanwhile, so that it is in view at the same place again.
	 */
	fun initialPosition(keys: AnchorKeys): ScrollPosition {
		val anchor = anchor ?: return position
		val target = FocusAnchors.resolve(anchor, keys) as? AnchorTarget.Item ?: return position
		val shift = target.index - anchor.index
		if (shift == 0) return position
		return ScrollPosition((position.index + shift).coerceIn(0, keys.size - 1), position.offset)
	}

	/**
	 * Index of the remembered item in a new state of the list (where it is now, see [FocusAnchors.resolve]), or -1
	 * without a remembered item or in an empty list. A selected index kept outside the memory may be out of date when
	 * items came or went while the list's view was away.
	 */
	fun focusedIndex(keys: AnchorKeys): Int {
		val anchor = anchor ?: return -1
		return (FocusAnchors.resolve(anchor, keys) as? AnchorTarget.Item)?.index ?: -1
	}
}

/** One [FocusMemory] per list, by the list's key: the rows of the home screen. */
class FocusMemories {
	private val memories = HashMap<Any, FocusMemory>()

	operator fun get(key: Any): FocusMemory = memories.getOrPut(key) { FocusMemory() }
}

/**
 * The focus memory of one screen. A ViewModel, so it outlives the screen's view: the view is torn down while a details
 * page is open and built anew on the way back.
 */
class TvFocusViewModel : ViewModel() {
	/** The page was on show before, maybe in an activity that is gone (another UI scale or theme). */
	var wasOnShow = false

	/** The screen's main list: the grid of a library, the column of rows on the home screen. */
	val list = FocusMemory()

	/** The rows of the home screen, by row key. */
	val rows = FocusMemories()
}
