package org.jellyfin.androidtv.util.sdk

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import java.util.UUID
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.jellyfin.sdk.api.client.exception.ApiClientException
import timber.log.Timber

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

/** How many requests for further files run at once. */
private const val PART_REQUESTS = 4

/** Whether the server knows further files of this video. */
internal val BaseItemDto.hasParts get() = (partCount ?: 0) > 1

/**
 * These videos, each followed by its further files. [load] asks the server for those of a video; one without an answer plays
 * without them instead of keeping all others from starting.
 */
internal suspend fun List<BaseItemDto>.withParts(load: suspend (BaseItemDto) -> List<BaseItemDto>): List<BaseItemDto> = coroutineScope {
	val listed = this@withParts.mapTo(mutableSetOf()) { it.id }
	val requests = Semaphore(PART_REQUESTS)
	val parts = this@withParts.map { item ->
		if (!item.hasParts) null
		else async {
			try {
				requests.withPermit { load(item) }.filter { it.id !in listed }
			} catch (err: ApiClientException) {
				Timber.w(err, "Unable to load the further files of ${item.id}")
				emptyList()
			}
		}
	}
	zip(parts).flatMap { (item, more) -> listOf(item) + more?.await().orEmpty() }
}
