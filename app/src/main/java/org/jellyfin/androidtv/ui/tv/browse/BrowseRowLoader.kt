package org.jellyfin.androidtv.ui.tv.browse

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemDtoQueryResult
import java.util.UUID

/** An answer to a row: the [contents] from the asked position on, of [total]. */
class BrowseRowPage(val contents: List<BrowseContent>, val total: Int = contents.size)

fun interface BrowseRowLoader {
	/** [limit] items from [start] on; null: the query as it is. */
	suspend fun load(query: BrowseRowQuery, start: Int, limit: Int?): BrowseRowPage
}

fun apiBrowseRowLoader(api: ApiClient) = BrowseRowLoader { query, start, limit ->
	withContext(Dispatchers.IO) {
		// Only paged rows say where they start, the others keep the limit of their query
		val startIndex = limit?.let { start }
		when (query) {
			is BrowseRowQuery.Items -> page(
				api.itemsApi.getItems(
					query.request.copy(startIndex = startIndex, limit = limit ?: query.request.limit)
				).content
			)

			is BrowseRowQuery.NextUp -> page(api.tvShowsApi.getNextUp(query.request).content.items)
			is BrowseRowQuery.Latest -> page(api.userLibraryApi.getLatestMedia(query.request).content)
			is BrowseRowQuery.Similar -> page(api.libraryApi.getSimilarItems(query.request).content.items)
			is BrowseRowQuery.Specials -> page(api.userLibraryApi.getSpecialFeatures(query.itemId).content)
			is BrowseRowQuery.Channels -> page(
				api.liveTvApi.getLiveTvChannels(
					query.request.copy(startIndex = startIndex, limit = limit ?: query.request.limit)
				).content
			)

			is BrowseRowQuery.Programs -> page(api.liveTvApi.getRecommendedPrograms(query.request).content.items)
			is BrowseRowQuery.Recordings -> page(
				api.liveTvApi.getRecordings(
					query.request.copy(startIndex = startIndex, limit = limit ?: query.request.limit)
				).content
			)

			BrowseRowQuery.SeriesTimers ->
				BrowseRowPage(api.liveTvApi.getSeriesTimers().content.items.map { BrowseContent.Timer(it) })

			is BrowseRowQuery.AdditionalParts -> page(api.videosApi.getAdditionalPart(query.itemId).content.items)
			is BrowseRowQuery.LocalTrailers -> page(api.userLibraryApi.getLocalTrailers(query.itemId).content)
			is BrowseRowQuery.Seasons -> page(api.tvShowsApi.getSeasons(query.request).content.items)
			is BrowseRowQuery.Upcoming -> page(api.tvShowsApi.getUpcomingEpisodes(query.request).content.items)
			is BrowseRowQuery.SeriesNextUp -> page(
				withFollowing(api.tvShowsApi.getNextUp(query.request).content.items) { next ->
					// Starting at the item itself, not at its number, keeps this right with absolute numbering or gaps
					api.tvShowsApi.getEpisodes(
						seriesId = requireNotNull(query.request.seriesId),
						seasonId = next.seasonId,
						startItemId = next.id,
						isMissing = false,
					).content.items
				}
			)

			is BrowseRowQuery.Following -> page(
				api.itemsApi.getItems(query.request).content.items.following(query.itemId, query.limit)
			)

			is BrowseRowQuery.People,
			is BrowseRowQuery.Chapters,
			is BrowseRowQuery.Fixed,
			BrowseRowQuery.Buttons -> BrowseRowPage(query.known.orEmpty())
		}
	}
}

/** A single next episode is shown with the rest of its season ([season] starts with it), several stay as they are. */
internal suspend fun withFollowing(
	nextUp: List<BaseItemDto>,
	season: suspend (BaseItemDto) -> List<BaseItemDto>,
): List<BaseItemDto> {
	val next = nextUp.singleOrNull()?.takeIf { it.seasonId != null } ?: return nextUp
	return listOf(next) + season(next).filterNot { it.id == next.id }
}

/** At most [limit] items after the one with [id]; none when it is not in the list. */
internal fun List<BaseItemDto>.following(id: UUID, limit: Int): List<BaseItemDto> {
	val index = indexOfFirst { it.id == id }
	return if (index < 0) emptyList() else drop(index + 1).take(limit)
}

private fun page(items: List<BaseItemDto>) = BrowseRowPage(items.map { BrowseContent.Item(it) })

private fun page(result: BaseItemDtoQueryResult) =
	BrowseRowPage(result.items.map { BrowseContent.Item(it) }, result.totalRecordCount)
