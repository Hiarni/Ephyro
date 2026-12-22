package org.jellyfin.androidtv.ui.tv.focus

/** Where the focus was in a list: the key of the item, and its index for when the key is gone. */
data class FocusAnchor(val key: Any, val index: Int)

/** Scroll position of a lazy list or grid: the first visible item and how far it is scrolled out of view. */
data class ScrollPosition(val index: Int = 0, val offset: Int = 0)

/** The keys of a list's items, in the order the lazy layout gets them. */
interface AnchorKeys {
	val size: Int
	fun keyAt(index: Int): Any

	companion object {
		val Empty: AnchorKeys = object : AnchorKeys {
			override val size = 0
			override fun keyAt(index: Int): Any = throw IndexOutOfBoundsException("No keys")
		}
	}
}

/** The keys of this list's items, read through [key] only when needed. */
fun <T> List<T>.anchorKeys(key: (T) -> Any): AnchorKeys = ListAnchorKeys(this, key)

private class ListAnchorKeys<T>(private val items: List<T>, private val key: (T) -> Any) : AnchorKeys {
	override val size get() = items.size
	override fun keyAt(index: Int) = key(items[index])
}

/** What gets the focus when a list comes back or is entered. */
sealed interface AnchorTarget {
	/** The item at [index] with [key]. */
	data class Item(val index: Int, val key: Any) : AnchorTarget

	/** The list is empty: a fixed replacement outside it (chips, header) takes the focus. */
	data object Fallback : AnchorTarget
}

object FocusAnchors {
	/**
	 * The item to focus for [anchor]: the item with its key wherever it is now; if the key is gone, the item now at its
	 * index (the last one if the list got shorter); without an anchor the first item; nothing in an empty list.
	 */
	fun resolve(anchor: FocusAnchor?, keys: AnchorKeys): AnchorTarget {
		if (keys.size == 0) return AnchorTarget.Fallback
		if (anchor == null) return AnchorTarget.Item(0, keys.keyAt(0))
		val found = indexOf(keys, anchor.key, anchor.index)
		val index = if (found >= 0) found else anchor.index.coerceIn(0, keys.size - 1)
		return AnchorTarget.Item(index, keys.keyAt(index))
	}

	/** Index of [key], searched outward from [hint] (an item usually moved only a little, if at all), or -1. */
	fun indexOf(keys: AnchorKeys, key: Any, hint: Int): Int {
		val size = keys.size
		if (size == 0) return -1
		val start = hint.coerceIn(0, size - 1)
		if (keys.keyAt(start) == key) return start
		var distance = 1
		while (start - distance >= 0 || start + distance < size) {
			val after = start + distance
			if (after < size && keys.keyAt(after) == key) return after
			val before = start - distance
			if (before >= 0 && keys.keyAt(before) == key) return before
			distance++
		}
		return -1
	}

	/**
	 * Of [count] placed items with the indices [indexAt], the position of the one nearest to [target] (the earlier one
	 * of two equally near), or -1 if nothing is placed.
	 */
	fun nearest(target: Int, count: Int, indexAt: (Int) -> Int): Int {
		var best = -1
		var bestIndex = 0
		var bestDistance = Int.MAX_VALUE
		for (position in 0 until count) {
			val index = indexAt(position)
			val distance = if (index >= target) index - target else target - index
			if (distance < bestDistance || (distance == bestDistance && index < bestIndex)) {
				best = position
				bestIndex = index
				bestDistance = distance
			}
		}
		return best
	}
}
