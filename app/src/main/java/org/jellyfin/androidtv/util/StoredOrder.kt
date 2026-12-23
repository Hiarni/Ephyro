package org.jellyfin.androidtv.util

/**
 * Orders the user made, kept as a list of keys. What such a list does not know (a new library, a button of a newer
 * version) goes where it is by default: right behind the one it follows there.
 */
object StoredOrder {
	fun parse(value: String): List<String> = value.split(',').filter { it.isNotBlank() }.distinct()

	fun serialize(keys: Collection<String>): String = keys.joinToString(",")

	/** [items], given in their default order, in the [stored] one. */
	fun <T> apply(items: List<T>, stored: List<String>, key: (T) -> String): List<T> {
		if (stored.isEmpty()) return items
		val byKey = items.associateBy(key)
		return insertMissing(stored.filter { it in byKey }, items.map(key)).map(byKey::getValue)
	}

	/**
	 * What to store after the user moved [key] by [by] places among the [shown] keys. Keys only [stored] (the libraries of
	 * another user) keep their place.
	 */
	fun move(shown: List<String>, stored: List<String>, key: String, by: Int): List<String> {
		val from = shown.indexOf(key)
		if (from < 0) return stored
		val moved = shown.toMutableList().apply { add((from + by).coerceIn(shown.indices), removeAt(from)) }
		return insertMissing(moved, stored)
	}

	/** [base] with the keys only [reference] has, each behind the one it follows there. */
	private fun insertMissing(base: List<String>, reference: List<String>): List<String> {
		val result = base.toMutableList()
		reference.forEachIndexed { index, key ->
			if (key !in result) result.add(if (index == 0) 0 else result.indexOf(reference[index - 1]) + 1, key)
		}
		return result
	}
}
