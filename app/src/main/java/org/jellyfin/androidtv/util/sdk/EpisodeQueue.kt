package org.jellyfin.androidtv.util.sdk

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import java.util.UUID

/**
 * The [chosen] episode and those after it. [load] asks the server for the episodes from one on.
 *
 * The chosen one may be another version of an episode. Servers know only the main version in their lists: some answer with that one,
 * which is not what the user chose, others with nothing at all. Then the ids of the other versions are tried.
 */
internal suspend fun episodeQueue(chosen: BaseItemDto, load: suspend (UUID) -> List<BaseItemDto>): List<BaseItemDto> {
	val versions = (listOf(chosen.id) + chosen.mediaSources.orEmpty().mapNotNull { it.id?.toUUIDOrNull() }).distinct()
	for (id in versions) {
		val found = load(id)
		val first = found.firstOrNull() ?: continue
		return when (first.id) {
			chosen.id -> found
			in versions -> listOf(chosen) + found.drop(1)
			else -> found
		}
	}
	return listOf(chosen)
}

/** These videos, each followed by its further files. [load] asks the server for those of a video. */
internal suspend fun List<BaseItemDto>.withParts(load: suspend (BaseItemDto) -> List<BaseItemDto>): List<BaseItemDto> {
	val listed = mapTo(mutableSetOf()) { it.id }
	return flatMap { item ->
		if ((item.partCount ?: 0) <= 1) listOf(item)
		else listOf(item) + load(item).filter { it.id !in listed }
	}
}
