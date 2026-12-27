package org.jellyfin.androidtv.ui.tv.browse

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.ui.browsing.BrowsingUtils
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
			is BrowseRowQuery.Episodes -> page(api.tvShowsApi.getEpisodes(query.request).content.items)
			is BrowseRowQuery.Upcoming -> page(api.tvShowsApi.getUpcomingEpisodes(query.request).content.items)
			is BrowseRowQuery.Following -> page(
				api.tvShowsApi.getEpisodes(query.request).content.items.filterNot { it.id == query.request.startItemId }
			)

			is BrowseRowQuery.People,
			is BrowseRowQuery.Chapters,
			is BrowseRowQuery.Fixed,
			BrowseRowQuery.Buttons -> BrowseRowPage(query.known.orEmpty())
		}
	}
}

private fun page(items: List<BaseItemDto>) = BrowseRowPage(items.map { BrowseContent.Item(it) })

private fun page(result: BaseItemDtoQueryResult) =
	BrowseRowPage(result.items.map { BrowseContent.Item(it) }, result.totalRecordCount)
