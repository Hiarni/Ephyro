package org.jellyfin.androidtv.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.playlistsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CreatePlaylistDto
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import timber.log.Timber
import java.net.HttpURLConnection.HTTP_FORBIDDEN
import java.net.HttpURLConnection.HTTP_NOT_FOUND
import java.time.Instant
import java.util.UUID

private val playlistTypes = setOf(
	BaseItemKind.MOVIE,
	BaseItemKind.SERIES,
	BaseItemKind.SEASON,
	BaseItemKind.EPISODE,
	BaseItemKind.VIDEO,
	BaseItemKind.MUSIC_VIDEO,
	BaseItemKind.MUSIC_ALBUM,
	BaseItemKind.AUDIO,
)

/** Whether to offer putting this title on a playlist. The server takes a series, season or album apart into its titles. */
fun BaseItemDto.fitsPlaylist() = type in playlistTypes && canPlay()

/** A playlist with the number of its [titles], null when the server does not say. */
data class PlaylistChoice(val id: UUID, val name: String, val titles: Int?)

/** Changes to playlists. Every call fails with an exception. */
interface PlaylistRepository {
	/** The playlists the user may change, by name. */
	suspend fun editable(): List<PlaylistChoice>

	/** Whether the user may change [playlist]. */
	suspend fun canEdit(playlist: UUID): Boolean
	suspend fun add(playlist: UUID, item: UUID)

	/** A new playlist only this user sees. */
	suspend fun create(name: String, item: UUID)

	/** Takes [entry] (BaseItemDto.playlistItemId) off the list. */
	suspend fun remove(playlist: UUID, entry: String)

	/** Moves [entry] so that it stands at [index]. */
	suspend fun move(playlist: UUID, entry: String, index: Int)
}

class ApiPlaylistRepository(
	private val api: ApiClient,
	private val userRepository: UserRepository,
	private val refresh: DataRefreshService,
) : PlaylistRepository {
	private val userId get() = userRepository.currentUser.value?.id

	override suspend fun editable(): List<PlaylistChoice> = withContext(Dispatchers.IO) {
		val lists = api.itemsApi.getItems(
			includeItemTypes = setOf(BaseItemKind.PLAYLIST),
			recursive = true,
			sortBy = setOf(ItemSortBy.SORT_NAME),
			fields = setOf(ItemFields.CHILD_COUNT),
			enableTotalRecordCount = false,
		).content.items
		// Those others share are in there as well, and only this tells them apart
		lists.map { list -> async { list.takeIf { knownEditable(it.id) } } }
			.awaitAll()
			.filterNotNull()
			.map { PlaylistChoice(it.id, it.name.orEmpty(), it.childCount) }
	}

	/** A single broken list must not keep the user from the others. */
	private suspend fun knownEditable(playlist: UUID): Boolean = try {
		canEdit(playlist)
	} catch (error: InvalidStatusException) {
		Timber.w(error, "Unable to get the rights for a playlist")
		false
	}

	override suspend fun canEdit(playlist: UUID): Boolean = withContext(Dispatchers.IO) {
		val user = userId ?: return@withContext false
		try {
			api.playlistsApi.getPlaylistUser(playlist, user).content.canEdit
		} catch (error: InvalidStatusException) {
			// Not found: a public list of someone else. A server that has a problem says nothing about the rights
			if (error.status != HTTP_FORBIDDEN && error.status != HTTP_NOT_FOUND) throw error
			Timber.d(error, "No rights for a playlist")
			false
		}
	}

	override suspend fun add(playlist: UUID, item: UUID): Unit = withContext(Dispatchers.IO) {
		api.playlistsApi.addItemToPlaylist(playlist, setOf(item), userId).content
		refresh.lastPlaylistAddition = Instant.now()
	}

	override suspend fun create(name: String, item: UUID): Unit = withContext(Dispatchers.IO) {
		api.playlistsApi.createPlaylist(CreatePlaylistDto(name = name, ids = listOf(item), userId = userId, users = emptyList(), isPublic = false))
	}

	override suspend fun remove(playlist: UUID, entry: String) = withContext(Dispatchers.IO) {
		api.playlistsApi.removeItemFromPlaylist(playlist.toString(), setOf(entry)).content
	}

	override suspend fun move(playlist: UUID, entry: String, index: Int) = withContext(Dispatchers.IO) {
		api.playlistsApi.moveItem(playlist.toString(), entry, index).content
	}
}
