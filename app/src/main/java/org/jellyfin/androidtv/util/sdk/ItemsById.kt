package org.jellyfin.androidtv.util.sdk

import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import java.util.UUID

/** The ids are part of the address, and servers and proxies refuse a long one. */
private const val IDS_PER_REQUEST = 100

/** The ids to play of a list from the remote control, at most [limit]: from the one at [index] on, or the end of the list. */
internal fun idsToPlay(ids: List<UUID>, index: Int?, limit: Int): List<UUID> {
	if (ids.size <= limit) return ids
	val from = (index ?: 0).coerceIn(0, ids.size - limit)
	return ids.subList(from, from + limit)
}

/** The titles with these [ids] in their order, without those the server does not know. [load] asks for some of them. */
internal suspend fun itemsById(ids: List<UUID>, load: suspend (List<UUID>) -> List<BaseItemDto>): List<BaseItemDto> {
	val found = ids.distinct().chunked(IDS_PER_REQUEST).flatMap { load(it) }.associateBy { it.id }
	return ids.mapNotNull { found[it] }
}

internal suspend fun ApiClient.itemsById(ids: List<UUID>): List<BaseItemDto> = itemsById(ids) { some ->
	itemsApi.getItems(ids = some, fields = ItemRepository.itemFields).content.items
}
