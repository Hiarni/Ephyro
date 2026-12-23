package org.jellyfin.androidtv.ui.tv.home

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.constant.ChangeTriggerType
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.request.GetLatestMediaRequest
import org.jellyfin.sdk.model.api.request.GetNextUpRequest
import org.jellyfin.sdk.model.api.request.GetRecommendedProgramsRequest
import org.jellyfin.sdk.model.api.request.GetRecordingsRequest
import org.jellyfin.sdk.model.api.request.GetResumeItemsRequest
import java.time.Instant
import java.time.LocalDateTime
import java.util.UUID

/** Loads the items of a home row from the server. The libraries and the Live TV buttons are no requests of a row. */
fun interface HomeRowLoader {
	suspend fun load(query: HomeRowQuery): List<BaseItemDto>
}

private const val LIMIT_LATEST = 50
private const val LIMIT_RESUME = 50
private const val LIMIT_RECORDINGS = 40
private const val LIMIT_NEXT_UP = 50
private const val LIMIT_ON_NOW = 20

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
					limit = LIMIT_LATEST,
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

			HomeRowQuery.Views,
			is HomeRowQuery.LiveTvButtons -> emptyList()
		}
	}
}

/** What happened elsewhere (player, details page, library changes), read when the home screen is shown again. */
interface HomeRefreshSignals {
	fun deletedItemId(): UUID?

	/** The deletion was shown, no other screen needs it anymore. */
	fun deletionHandled()

	/** When [trigger] happened last, or null. */
	fun last(trigger: ChangeTriggerType): Instant?
}

class DataRefreshHomeSignals(private val service: DataRefreshService) : HomeRefreshSignals {
	override fun deletedItemId(): UUID? = service.lastDeletedItemId

	override fun deletionHandled() {
		service.lastDeletedItemId = null
	}

	override fun last(trigger: ChangeTriggerType): Instant? = when (trigger) {
		ChangeTriggerType.LibraryUpdated -> service.lastLibraryChange
		ChangeTriggerType.MoviePlayback -> service.lastMoviePlayback
		ChangeTriggerType.TvPlayback -> service.lastTvPlayback
		ChangeTriggerType.MusicPlayback -> service.lastPlayback
		ChangeTriggerType.FavoriteUpdate -> service.lastFavoriteUpdate
	}
}
