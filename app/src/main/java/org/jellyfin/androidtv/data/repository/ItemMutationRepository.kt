package org.jellyfin.androidtv.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.UUID
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UpdateUserItemDataDto
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.time.Instant

/** What can be on the watchlist. */
val watchlistTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES)

/**
 * Whether the title is on the watchlist. The server keeps no such list: its "like" stands for it, which it has per user
 * for every title and no app of Jellyfin shows. (A playlist would take a series apart into its episodes.)
 */
val UserItemDataDto?.onWatchlist get() = this?.likes == true

/** Whether to offer the watchlist for this title: once seen there is no reason to put it there. */
fun BaseItemDto.offersWatchlist(userData: UserItemDataDto? = this.userData) =
	type in watchlistTypes && userData != null && (!userData.played || userData.onWatchlist)

interface ItemMutationRepository {
	suspend fun setFavorite(item: UUID, favorite: Boolean): UserItemDataDto
	suspend fun setPlayed(item: UUID, played: Boolean): UserItemDataDto
	suspend fun setWatchlist(item: UUID, marked: Boolean): UserItemDataDto

	/** Starts the item from the beginning next time; whether it counts as watched stays as it is. */
	suspend fun forgetPosition(item: UUID): UserItemDataDto
}

class ItemMutationRepositoryImpl(
	private val api: ApiClient,
	private val dataRefreshService: DataRefreshService,
) : ItemMutationRepository {
	override suspend fun setFavorite(item: UUID, favorite: Boolean): UserItemDataDto {
		val response by when {
			favorite -> withContext(Dispatchers.IO) { api.userLibraryApi.markFavoriteItem(itemId = item) }
			else -> withContext(Dispatchers.IO) { api.userLibraryApi.unmarkFavoriteItem(itemId = item) }
		}

		dataRefreshService.userDataChanged(listOf(item))
		dataRefreshService.lastFavoriteUpdate = Instant.now()
		return response
	}

	override suspend fun setPlayed(item: UUID, played: Boolean): UserItemDataDto {
		val response by when {
			played -> withContext(Dispatchers.IO) { api.playStateApi.markPlayedItem(itemId = item) }
			else -> withContext(Dispatchers.IO) { api.playStateApi.markUnplayedItem(itemId = item) }
		}

		resumeChanged(item)
		return response
	}

	override suspend fun forgetPosition(item: UUID): UserItemDataDto {
		val response = withContext(Dispatchers.IO) {
			// Only what is named here changes on the server
			api.itemsApi.updateItemUserData(itemId = item, data = UpdateUserItemDataDto(playbackPositionTicks = 0)).content
		}

		resumeChanged(item)
		return response
	}

	/** Resume and next up change, whichever kind the item is. */
	private fun resumeChanged(item: UUID) {
		dataRefreshService.forgetPosition(item)
		dataRefreshService.userDataChanged(listOf(item))
		val now = Instant.now()
		dataRefreshService.lastMoviePlayback = now
		dataRefreshService.lastTvPlayback = now
	}

	override suspend fun setWatchlist(item: UUID, marked: Boolean): UserItemDataDto {
		val response by when {
			marked -> withContext(Dispatchers.IO) { api.userLibraryApi.updateUserItemRating(itemId = item, likes = true) }
			else -> withContext(Dispatchers.IO) { api.userLibraryApi.deleteUserItemRating(itemId = item) }
		}

		dataRefreshService.userDataChanged(listOf(item))
		dataRefreshService.lastFavoriteUpdate = Instant.now()
		return response
	}
}
