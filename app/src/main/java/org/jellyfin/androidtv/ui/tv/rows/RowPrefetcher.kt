package org.jellyfin.androidtv.ui.tv.rows

import org.jellyfin.androidtv.ui.tv.card.CardImagePrefetcher
import org.jellyfin.androidtv.ui.tv.focus.FocusMemories

/**
 * Loads the covers of the rows the selection is heading for, when it changes the row: the column builds only the next
 * row ahead, so a held key would run into rows whose covers are still on the server. Main thread only.
 */
class RowPrefetcher(private val prefetcher: CardImagePrefetcher, private val memories: FocusMemories) {
	private var last = -1
	private var lastKey: String? = null
	private var lastRows: List<TvColumnRow>? = null

	fun onRow(rows: List<TvColumnRow>, rowKey: String) {
		val index = rows.indexOfFirst { it.key == rowKey }
		if (index < 0 || (rowKey == lastKey && rows === lastRows)) return
		val forward = index >= last
		last = index
		lastKey = rowKey
		lastRows = rows
		val models = prefetchRows(index, rows.size, forward).flatMap { ahead ->
			val row = rows[ahead] as? ItemRow ?: return@flatMap emptyList()
			// A row left scrolled comes back where it was
			val first = memories[row.key].anchor?.index?.minus(CARDS_BEFORE)?.coerceIn(0, row.entries.size) ?: 0
			row.entries.subList(first, minOf(first + CARDS, row.entries.size)).map { it.model }
		}
		prefetcher.prefetch(models, generation = 0, forward = forward)
	}

	fun cancel() {
		last = -1
		lastKey = null
		lastRows = null
		prefetcher.cancel()
	}

	companion object {
		// A row on a 1080p screen shows about seven cards
		private const val CARDS = 8
		private const val CARDS_BEFORE = 4
		private const val ROWS = 2

		/** The rows to load ahead from the row [index], the next one first. */
		fun prefetchRows(index: Int, count: Int, forward: Boolean): List<Int> =
			(1..ROWS).map { if (forward) index + it else index - it }.filter { it in 0 until count }
	}
}
