package org.jellyfin.androidtv.ui.tv.home

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.data.repository.watchlistTypes
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetLatestMediaRequest
import org.jellyfin.sdk.model.api.request.GetNextUpRequest
import org.jellyfin.sdk.model.api.request.GetRecommendedProgramsRequest
import org.jellyfin.sdk.model.api.request.GetRecordingsRequest
import org.jellyfin.sdk.model.api.request.GetResumeItemsRequest
import java.time.LocalDateTime

/** Loads the items of a home row from the server. The libraries and the Live TV buttons are no requests of a row. */
fun interface HomeRowLoader {
	suspend fun load(query: HomeRowQuery): List<BaseItemDto>
}

private const val LIMIT_RESUME = 50
private const val LIMIT_RECORDINGS = 40
private const val LIMIT_NEXT_UP = 50
private const val LIMIT_ON_NOW = 20
private const val LIMIT_WATCHLIST = 50
private const val LIMIT_FAVORITES = 50

/** What was seen stays marked on the server and is left out here, so more is asked for than shown. */
private const val LIMIT_WATCHLIST_MARKED = 300

fun apiHomeRowLoader(api: ApiClient) = HomeRowLoader { query ->
	withContext(Dispatchers.IO) {
		when (query) {
			is HomeRowQuery.Resume -> api.itemsApi.getResumeItems(
				GetResumeItemsRequest(
					limit = LIMIT_RESUME,
					fields = ItemRepository.browseFields,
					imageTypeLimit = 1,
					enableTotalRecordCount = false,
					mediaTypes = listOf(query.mediaType),
					excludeItemTypes = setOf(BaseItemKind.AUDIO_BOOK),
				)
			).content.items

			is HomeRowQuery.NextUp -> api.tvShowsApi.getNextUp(
				GetNextUpRequest(
					imageTypeLimit = 1,
					limit = LIMIT_NEXT_UP,
					enableResumable = false,
					fields = ItemRepository.browseFields,
					nextUpDateCutoff = query.maxDays.takeIf { it > 0 }?.let { LocalDateTime.now().minusDays(it.toLong()) },
				)
			).content.items

			is HomeRowQuery.Latest -> api.userLibraryApi.getLatestMedia(
				GetLatestMediaRequest(
					fields = ItemRepository.browseFields,
					imageTypeLimit = 1,
					parentId = query.libraryId,
					groupItems = true,
					limit = query.count,
				)
			).content

			HomeRowQuery.Recordings -> api.liveTvApi.getRecordings(
				GetRecordingsRequest(
					fields = ItemRepository.itemFields,
					enableImages = true,
					limit = LIMIT_RECORDINGS,
				)
			).content.items

			HomeRowQuery.OnNow -> api.liveTvApi.getRecommendedPrograms(
				GetRecommendedProgramsRequest(
					isAiring = true,
					fields = ItemRepository.itemFields,
					imageTypeLimit = 1,
					enableTotalRecordCount = false,
					limit = LIMIT_ON_NOW,
				)
			).content.items

			HomeRowQuery.Watchlist -> api.itemsApi.getItems(
				GetItemsRequest(
					includeItemTypes = watchlistTypes,
					recursive = true,
					// A server that groups films into their collections would answer with those
					collapseBoxSetItems = false,
					filters = setOf(ItemFilter.LIKES),
					sortBy = setOf(ItemSortBy.DATE_CREATED),
					sortOrder = setOf(SortOrder.DESCENDING),
					fields = ItemRepository.browseFields,
					imageTypeLimit = 1,
					enableTotalRecordCount = false,
					limit = LIMIT_WATCHLIST_MARKED,
				)
			).content.items.filter { it.userData?.played != true }.take(LIMIT_WATCHLIST)

			HomeRowQuery.Favorites -> api.itemsApi.getItems(
				GetItemsRequest(
					includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.BOX_SET),
					recursive = true,
					collapseBoxSetItems = false,
					isFavorite = true,
					sortBy = setOf(ItemSortBy.DATE_CREATED),
					sortOrder = setOf(SortOrder.DESCENDING),
					fields = ItemRepository.browseFields,
					imageTypeLimit = 1,
					enableTotalRecordCount = false,
					limit = LIMIT_FAVORITES,
				)
			).content.items

			HomeRowQuery.Views,
			is HomeRowQuery.LiveTvButtons -> emptyList()
		}
	}
}
