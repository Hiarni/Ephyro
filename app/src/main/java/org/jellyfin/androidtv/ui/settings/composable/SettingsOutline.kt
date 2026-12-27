package org.jellyfin.androidtv.ui.settings.composable

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable

/**
 * What a settings page consists of: its groups in order and how many entries each of them has. Headings and notes are
 * items of the list too, but nothing to stop at, so they do not count. [titles] has the headings by their index.
 */
@Immutable
class SettingsOutline(private val items: List<Item>, private val titles: Map<Int, Title> = emptyMap()) {
	enum class Item { ENTRY, GROUP, NOTE }

	/** The name of a group: a text of the app, or one that comes from the server. */
	@Immutable
	data class Title(@StringRes val res: Int = 0, val name: String = "")

	/** Entry [number] of [entries], in the [group] with that place in [groups] and its [title]. */
	@Immutable
	data class Position(val number: Int, val group: Int, val title: Title?)

	/** How many entries lie above and below the visible part. */
	@Immutable
	data class Hidden(val above: Int, val below: Int)

	// The first group is the part before any heading. Groups without entries are left out
	private val entriesPerGroup = items.fold(mutableListOf(0)) { groups, item ->
		if (item == Item.GROUP) groups += 0
		if (item == Item.ENTRY) groups[groups.lastIndex]++
		groups
	}

	/** The groups as numbers of entries, in order. */
	val groups: List<Int> = entriesPerGroup.filter { it > 0 }

	val entries: Int = groups.sum()

	/** Where the entry at [index] of the list is, null for anything that is not an entry. */
	fun position(index: Int): Position? {
		if (items.getOrNull(index) != Item.ENTRY) return null
		val before = items.subList(0, index)
		val heading = before.count { it == Item.GROUP }
		return Position(
			number = before.count { it == Item.ENTRY } + 1,
			group = entriesPerGroup.take(heading).count { it > 0 },
			title = titles[before.lastIndexOf(Item.GROUP)],
		)
	}

	/** The number of entries before the item at [first] and after the one at [last], the ends of the visible part. */
	fun hidden(first: Int, last: Int) = Hidden(
		above = items.take(first.coerceAtLeast(0)).count { it == Item.ENTRY },
		below = items.drop(last + 1).count { it == Item.ENTRY },
	)

	/** Start and end of each group on a gauge of this [length], with [gap] between them. */
	fun segments(length: Float, gap: Float): List<ClosedFloatingPointRange<Float>> {
		if (entries == 0) return emptyList()
		val unit = unit(length, gap)
		var start = 0f
		return groups.map { size ->
			val end = start + size * unit
			(start..end).also { start = end + gap }
		}
	}

	/** The middle of the entry at [position] on that gauge. */
	fun point(position: Position, length: Float, gap: Float): Float =
		(position.number - 0.5f) * unit(length, gap) + position.group * gap

	private fun unit(length: Float, gap: Float) = ((length - gap * (groups.size - 1)) / entries).coerceAtLeast(0f)
}
