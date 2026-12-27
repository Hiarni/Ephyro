package org.jellyfin.androidtv.ui.tv.rows

import androidx.compose.runtime.Immutable
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.tv.card.CardModel

/** One card of a row. */
@Immutable
class RowEntry(val row: BaseRowItem, val model: CardModel)

/** One row of a screen of rows (home, favorites, search): a row of cards or something of its own (notifications). */
interface TvColumnRow {
	/** Unique on the screen and stable: focus and position of the row are remembered by it. */
	val key: String

	/** The row below belongs to this one: the column stays where it is when the focus goes from one to the other. */
	val holdsNext: Boolean get() = false
}

/** A row of item cards. */
@Immutable
class ItemRow(
	override val key: String,
	val title: String?,
	val entries: List<RowEntry>,
	/** The query behind the row for the item launcher (photos, music); null for plain lists. */
	val queryType: QueryType? = null,
	/** Which backdrop switch the row belongs to (HomeBackdrop); null: always on. */
	val backdropKey: String? = null,
) : TvColumnRow

/** The card with [key] of the row [rowKey], or null. */
fun List<TvColumnRow>.findEntry(rowKey: String, key: String): RowEntry? =
	(firstOrNull { it.key == rowKey } as? ItemRow)?.entries?.firstOrNull { it.model.key == key }

/**
 * Builds the cards of a row from its [items], off the main thread. A card whose item did not change is taken over from
 * [previous] as it is, so a refreshed row only draws what is new. Keys are unique in the row: an item shown twice gets
 * its position appended.
 */
fun <T : Any> buildRowEntries(
	items: List<T>,
	previous: List<RowEntry>,
	id: (T) -> String,
	unchanged: (entry: RowEntry, item: T) -> Boolean,
	create: (item: T, key: String) -> RowEntry,
): List<RowEntry> {
	val before = previous.associateBy { it.model.key }
	val keys = HashSet<String>()
	return items.mapIndexed { index, item ->
		val base = id(item)
		val key = if (keys.add(base)) base else "$base-$index".also(keys::add)
		before[key]?.takeIf { unchanged(it, item) } ?: create(item, key)
	}
}
