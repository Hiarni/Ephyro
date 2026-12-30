package org.jellyfin.androidtv.ui.tv.tracks

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.util.sdk.SdkPlaybackHelper
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.playlistsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.util.UUID

/** Songs in the list of the favorite ones, a new choice every time it is opened. */
private const val FAVORITE_SONGS = 100

/** More than the player takes at once: what was added last stands at the end, and must be there to move or remove it. */
private const val PLAYLIST_LIMIT = 2_000

/** Everything [load] has, asked for [page] by [page], but no more than [most]. */
internal suspend fun <T> inPages(page: Int, most: Int, load: suspend (start: Int, limit: Int) -> List<T>): List<T> = buildList {
	do {
		val part = load(size, page)
		addAll(part)
	} while (part.size == page && size < most)
}

/** What a track list asks of the server; every call fails with an exception. */
interface TrackListServer {
	suspend fun item(id: UUID): BaseItemDto

	/** What is on the album or playlist [list], in its order. */
	suspend fun tracks(list: BaseItemDto): List<BaseItemDto>

	/** Some of the favorite songs of the music library [parent], in any order. */
	suspend fun favoriteSongs(parent: UUID): List<BaseItemDto>
	suspend fun setFavorite(id: UUID, favorite: Boolean): UserItemDataDto
}

class ApiTrackListServer(
	private val api: ApiClient,
	private val mutations: ItemMutationRepository,
) : TrackListServer {
	override suspend fun item(id: UUID) = withContext(Dispatchers.IO) { api.userLibraryApi.getItem(id).content }

	override suspend fun tracks(list: BaseItemDto) = withContext(Dispatchers.IO) {
		if (list.type == BaseItemKind.PLAYLIST) inPages(SdkPlaybackHelper.ITEM_QUERY_LIMIT, PLAYLIST_LIMIT) { start, limit ->
			api.playlistsApi.getPlaylistItems(
				playlistId = list.id,
				startIndex = start,
				limit = limit,
				fields = ItemRepository.itemFields,
			).content.items
		}
		else api.itemsApi.getItems(
			parentId = list.id,
			includeItemTypes = setOf(BaseItemKind.AUDIO),
			recursive = true,
			sortBy = setOf(ItemSortBy.SORT_NAME),
			limit = SdkPlaybackHelper.ITEM_QUERY_LIMIT,
			fields = ItemRepository.itemFields,
		).content.items
	}

	override suspend fun favoriteSongs(parent: UUID) = withContext(Dispatchers.IO) {
		api.itemsApi.getItems(
			parentId = parent,
			includeItemTypes = setOf(BaseItemKind.AUDIO),
			recursive = true,
			filters = setOf(ItemFilter.IS_FAVORITE_OR_LIKES),
			sortBy = setOf(ItemSortBy.RANDOM),
			limit = FAVORITE_SONGS,
			fields = ItemRepository.itemFields,
		).content.items
	}

	override suspend fun setFavorite(id: UUID, favorite: Boolean) = mutations.setFavorite(id, favorite)
}
