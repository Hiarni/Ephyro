package org.jellyfin.androidtv.ui.tv.library

import kotlin.math.abs

/**
 * Where the letters of the letter bar start in a library query, from the sort names of all its titles in the query's
 * order ([LibrarySource.sortNames], one light request without images, user data or other fields): a jump then knows its
 * place at once, without a count on the server. The place of a letter is the number of titles in its range
 * ([libraryLetterRange]), counted the way the server counts (nameLessThan, nameStartsWithOrGreater: the lower case sort
 * name in plain code point order), so ascending, descending and "#" land where the count would. The names are the
 * server's sort names (else the name), in lower case as the server keeps them.
 */
class LibraryLetterIndex(sortNames: List<String>) {
	private val names: List<String> = sortNames.map(String::lowercase)

	/** Number of titles in the query when the index was made. */
	val size: Int get() = names.size

	// The place of every letter asked for so far: the names do not change
	private val places = HashMap<LibraryNameRange, Int>()

	/** The number of titles whose sort name lies in [range]: the place of the letter the range belongs to. */
	fun count(range: LibraryNameRange): Int = synchronized(places) {
		places.getOrPut(range) { names.count(range::holds) }
	}

	companion object {
		/** The index of titles that are all loaded already (the whole query fit on the first page). */
		fun of(entries: List<LibraryEntry>) = LibraryLetterIndex(entries.map { libraryIndexName(it.item.sortName, it.item.name) })

		/** Libraries with more titles than this keep counting on the server: the light list would grow too long. */
		const val MAX_TITLES = 10_000
	}
}

/** The name a title sorts by: its sort name, else its name (the server fills the sort name for every title). */
fun libraryIndexName(sortName: String?, name: String?): String = (sortName ?: name).orEmpty()

/** Whether the lower case sort [name] lies in this range, as the server compares. */
fun LibraryNameRange.holds(name: String): Boolean =
	(lessThan == null || name < lessThan) && (startsWithOrGreater == null || name >= startsWithOrGreater)

/**
 * The place of a letter at [index] checked against the loaded [entries] (every title up to it is there): right when the
 * title before it lies in [range] (comes before the letter) and the one at it does not. Otherwise the pages differ from
 * the letter index (titles added, removed or renamed since it was made, or the server orders some names differently):
 * the place is then where that holds in the loaded titles, the nearest one to [index]. Null when none of them fits and
 * the title at [index] still comes before the letter: the place lies beyond the loaded titles (more titles came before
 * it than the pages reach past [index]), only a count can tell where. When [index] lies beyond the loaded titles, or
 * nothing fits otherwise, it stays.
 */
fun libraryLetterPlace(index: Int, entries: List<LibraryEntry>, range: LibraryNameRange): Int? {
	if (index !in entries.indices) return index
	val fits = { position: Int -> !entries.comesBefore(position, range) && (position == 0 || entries.comesBefore(position - 1, range)) }
	if (fits(index)) return index
	var best: Int? = null
	var distance = Int.MAX_VALUE
	for (position in entries.indices) {
		val away = abs(position - index)
		if (away < distance && fits(position)) {
			best = position
			distance = away
		}
	}
	return best ?: index.takeUnless { entries.comesBefore(it, range) }
}

// Whether the title at [position] comes before the letter of [range]
private fun List<LibraryEntry>.comesBefore(position: Int, range: LibraryNameRange): Boolean {
	val item = this[position].item
	return range.holds(libraryIndexName(item.sortName, item.name).lowercase())
}
