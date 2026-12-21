package org.jellyfin.androidtv.ui.favorites

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.search.SearchResultGroup
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.personsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetPersonsRequest
import timber.log.Timber

/** Everything the user marked with the heart, one row per kind. */
class FavoritesViewModel(
	private val apiClient: ApiClient,
) : ViewModel() {
	companion object {
		private const val ROW_LIMIT = 100

		private val groups = listOf(
			R.string.lbl_movies to BaseItemKind.MOVIE,
			R.string.lbl_series to BaseItemKind.SERIES,
			R.string.lbl_episodes to BaseItemKind.EPISODE,
			R.string.lbl_videos to BaseItemKind.VIDEO,
			R.string.lbl_collections to BaseItemKind.BOX_SET,
			R.string.lbl_playlists to BaseItemKind.PLAYLIST,
			R.string.channels to BaseItemKind.TV_CHANNEL,
			R.string.lbl_artists to BaseItemKind.MUSIC_ARTIST,
			R.string.lbl_albums to BaseItemKind.MUSIC_ALBUM,
			R.string.lbl_songs to BaseItemKind.AUDIO,
			R.string.photos to BaseItemKind.PHOTO,
		)
	}

	private val _groups = MutableStateFlow<List<SearchResultGroup>?>(null)

	/** null while loading, then the rows that have at least one favourite */
	val favorites = _groups.asStateFlow()

	fun load() {
		viewModelScope.launch {
			val rows = groups.map { (label, kind) ->
				async { SearchResultGroup(label, loadItems(kind)) }
			} + async { SearchResultGroup(R.string.lbl_people, loadPeople()) }

			_groups.value = rows.awaitAll().filter { it.items.isNotEmpty() }
		}
	}

	private suspend fun loadItems(kind: BaseItemKind): List<BaseItemDto> = try {
		withContext(Dispatchers.IO) {
			apiClient.itemsApi.getItems(
				GetItemsRequest(
					isFavorite = true,
					includeItemTypes = setOf(kind),
					recursive = true,
					sortBy = setOf(ItemSortBy.SORT_NAME),
					limit = ROW_LIMIT,
					imageTypeLimit = 1,
					fields = ItemRepository.itemFields,
					enableTotalRecordCount = false,
				)
			).content.items
		}
	} catch (e: ApiClientException) {
		Timber.w(e, "Failed to load favourite %s", kind)
		emptyList()
	}

	private suspend fun loadPeople(): List<BaseItemDto> = try {
		withContext(Dispatchers.IO) {
			apiClient.personsApi.getPersons(
				GetPersonsRequest(
					isFavorite = true,
					limit = ROW_LIMIT,
					fields = ItemRepository.itemFields,
				)
			).content.items
		}
	} catch (e: ApiClientException) {
		Timber.w(e, "Failed to load favourite people")
		emptyList()
	}
}
