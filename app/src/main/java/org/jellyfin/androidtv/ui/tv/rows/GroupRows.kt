package org.jellyfin.androidtv.ui.tv.rows

import android.content.Context
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.search.SearchResultGroup
import org.jellyfin.androidtv.ui.tv.card.CardListStyle
import org.jellyfin.androidtv.ui.tv.card.CardModelFactory
import org.jellyfin.androidtv.ui.tv.card.CardSettings
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import java.util.UUID

/** Makes titles and cards of rows that show one kind of item each (favorites, search). */
interface GroupRowFactory {
	fun title(labelRes: Int): String

	/** Off the main thread. */
	fun entry(item: BaseItemDto, key: String): RowEntry
}

class CardGroupRowFactory(
	private val context: Context,
	api: ApiClient,
	settings: CardSettings,
) : GroupRowFactory {
	private val cards = CardModelFactory(context.applicationContext, api, settings)

	override fun title(labelRes: Int): String = context.getString(labelRes)

	override fun entry(item: BaseItemDto, key: String): RowEntry {
		val row = BaseItemDtoBaseRowItem(item)
		return RowEntry(row, cards.create(row, CardListStyle(), key))
	}
}

/**
 * The rows of [groups], without the empty ones; cards of unchanged items are taken over from [previous]. Rows of another
 * [generation] (a new search) have other keys, so they start at their first card. Off the main thread.
 */
fun buildGroupRows(
	groups: Collection<SearchResultGroup>,
	previous: List<ItemRow>,
	factory: GroupRowFactory,
	generation: Int = 0,
): List<ItemRow> = groups.filter { it.items.isNotEmpty() }.map { group ->
	val key = "group-${group.labelRes}-$generation"
	val before = previous.firstOrNull { it.key == key }?.entries.orEmpty()
	ItemRow(
		key = key,
		title = factory.title(group.labelRes),
		entries = buildRowEntries(
			items = group.items.toList(),
			previous = before,
			id = { it.id.toString() },
			unchanged = { entry, item -> entry.row.baseItem == item },
			create = factory::entry,
		),
		queryType = QueryType.Search,
	)
}

/** The groups with [item] in place of its older version, or without it when null. */
fun Collection<SearchResultGroup>.replaceItem(id: UUID, item: BaseItemDto?): List<SearchResultGroup> = map { group ->
	if (group.items.none { it.id == id }) group
	else group.copy(items = group.items.mapNotNull { if (it.id == id) item else it })
}

/** The groups without the item [id] that was deleted and what went with it. */
fun Collection<SearchResultGroup>.withoutDeleted(id: UUID): List<SearchResultGroup> = map { group ->
	if (group.items.none { it.isDeleted(id) }) group
	else group.copy(items = group.items.filterNot { it.isDeleted(id) })
}
