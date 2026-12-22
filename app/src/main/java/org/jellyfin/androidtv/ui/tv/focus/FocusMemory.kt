package org.jellyfin.androidtv.ui.tv.focus

import androidx.lifecycle.ViewModel

/**
 * What one list remembers while its view is away (details page and back, a row scrolled out of view): the item that
 * had the focus and the scroll position. Plain fields: written when a card gets the focus and when the list leaves the
 * composition, read when a list is built or entered, never while composing cards.
 */
class FocusMemory {
	var anchor: FocusAnchor? = null
	var position: ScrollPosition = ScrollPosition()

	/** Starts over (a new query): the first item, from the start. */
	fun clear() {
		anchor = null
		position = ScrollPosition()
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
}

/** One [FocusMemory] per list, by the list's key: the rows of the home screen. */
class FocusMemories {
	private val memories = HashMap<Any, FocusMemory>()

	val size: Int get() = memories.size

	operator fun get(key: Any): FocusMemory = memories.getOrPut(key) { FocusMemory() }
}

/**
 * The focus memory of one screen. A ViewModel, so it outlives the screen's view: the view is torn down while a details
 * page is open and built anew on the way back.
 */
class TvFocusViewModel : ViewModel() {
	/** The screen's main list: the grid of a library, the column of rows on the home screen. */
	val list = FocusMemory()

	/** The rows of the home screen, by row key. */
	val rows = FocusMemories()
}
