package org.jellyfin.androidtv.ui.base.badge

/** Measured numbers kept for drawing: every number on screen in every card size, with room to scroll. */
internal const val CARD_BADGE_NUMBER_CACHE = 128

/**
 * The slots of a small least-recently-used cache: [touch] marks a slot as just used, [claim] hands out an empty slot
 * or the one used longest ago. Lookups scan the slots, nothing is allocated; main thread only.
 */
internal class CardBadgeLruSlots(val capacity: Int) {
	// Last use of each slot, 0 while empty
	private val used = LongArray(capacity)
	private var clock = 0L

	fun isFilled(slot: Int): Boolean = used[slot] != 0L

	fun touch(slot: Int) {
		used[slot] = ++clock
	}

	/** An empty slot or the least recently used one, marked as used. */
	fun claim(): Int {
		var victim = 0
		for (i in 0 until capacity) {
			if (used[i] == 0L) {
				victim = i
				break
			}
			if (used[i] < used[victim]) victim = i
		}
		touch(victim)
		return victim
	}
}

/** A least-recently-used cache of [capacity] values by a long key; a hit keeps its value, nothing is allocated. */
internal class CardBadgeLru<T : Any>(capacity: Int) {
	private val slots = CardBadgeLruSlots(capacity)
	private val keys = LongArray(capacity)
	private val values = arrayOfNulls<Any>(capacity)

	@Suppress("UNCHECKED_CAST")
	operator fun get(key: Long): T? {
		for (i in 0 until slots.capacity) {
			if (slots.isFilled(i) && keys[i] == key) {
				slots.touch(i)
				return values[i] as T
			}
		}
		return null
	}

	operator fun set(key: Long, value: T) {
		val slot = slots.claim()
		keys[slot] = key
		values[slot] = value
	}
}

/** The cache key of two ints, [high] in the upper half. */
internal fun cardBadgeCacheKey(high: Int, low: Int): Long = (high.toLong() shl 32) or (low.toLong() and 0xFFFFFFFFL)
