package org.jellyfin.androidtv.ui.player.photo

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import timber.log.Timber
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds

/** What the photo player asks of the server; every call fails with an exception. */
interface PhotoServer {
	suspend fun photo(id: UUID): BaseItemDto

	/** The photos next to [photo], in the order the list it was opened from shows them. */
	suspend fun album(photo: BaseItemDto, sortBy: Collection<ItemSortBy>, sortOrder: SortOrder): List<BaseItemDto>
}

class ApiPhotoServer(private val api: ApiClient) : PhotoServer {
	override suspend fun photo(id: UUID) = withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = id).content }

	override suspend fun album(photo: BaseItemDto, sortBy: Collection<ItemSortBy>, sortOrder: SortOrder) = withContext(Dispatchers.IO) {
		api.itemsApi.getItems(
			parentId = photo.parentId,
			includeItemTypes = setOf(BaseItemKind.PHOTO),
			// Name and picture are all it shows, and an album may hold thousands
			fields = setOf(ItemFields.PRIMARY_IMAGE_ASPECT_RATIO),
			sortBy = sortBy,
			sortOrder = listOf(sortOrder),
		).content.items
	}
}

class PhotoPlayerViewModel(
	private val server: PhotoServer,
	private val userPreferences: UserPreferences,
) : ViewModel() {
	private var album: List<BaseItemDto> = emptyList()
	private var albumIndex = -1

	private val _currentItem = MutableStateFlow<BaseItemDto?>(null)
	val currentItem = _currentItem.asStateFlow()

	private val _settingsVisible = MutableStateFlow(false)
	val settingsVisible = _settingsVisible.asStateFlow()

	/** Shows the photo [id] and gets its album; false when the photo cannot be loaded. */
	suspend fun loadItem(id: UUID, sortBy: Collection<ItemSortBy>, sortOrder: SortOrder): Boolean {
		// Built anew (a change of the display): the photo it was on stays
		if (album.isNotEmpty()) return true
		val photo = attempt { server.photo(id) } ?: return false
		_currentItem.value = photo

		// The album may be missing the photo, or be empty when the server takes its files for invalid
		val photos = attempt { server.album(photo, sortBy, sortOrder) }.orEmpty()
		album = if (photos.any { it.id == id }) photos else listOf(photo) + photos
		albumIndex = album.indexOfFirst { it.id == id }
		return true
	}

	private suspend fun <T : Any> attempt(request: suspend () -> T): T? = try {
		request()
	} catch (error: ApiClientException) {
		Timber.w(error, "Unable to load a photo or its album")
		null
	}

	// Album actions

	fun showNext() {
		if (album.isEmpty()) return

		albumIndex = (albumIndex + 1) % album.size

		_currentItem.value = album[albumIndex]
		restartPresentation()
	}

	fun showPrevious() {
		if (album.isEmpty()) return

		albumIndex = (albumIndex - 1).mod(album.size)

		_currentItem.value = album[albumIndex]
		restartPresentation()
	}

	// Presentation

	private var presentationJob: Job? = null
	private val _presentationActive = MutableStateFlow(false)
	val presentationActive = _presentationActive.asStateFlow()

	private fun createPresentationJob() = viewModelScope.launch {
		val photoPlayerPresentationDelay = userPreferences[UserPreferences.photoPlayerPresentationDelay].milliseconds

		while (isActive) {
			delay(photoPlayerPresentationDelay)
			showNext()
		}
	}

	private var autoPlayed = false

	/** Starts the slideshow the player was opened for, once: built anew it stays as the user left it. */
	fun autoPlay() {
		if (autoPlayed) return
		autoPlayed = true
		startPresentation()
	}

	fun startPresentation() {
		if (presentationActive.value) return
		_presentationActive.value = true

		presentationJob = createPresentationJob()
	}

	fun restartPresentation() {
		if (!presentationActive.value) return

		presentationJob?.cancel()
		presentationJob = createPresentationJob()
	}

	fun stopPresentation() {
		if (!presentationActive.value) return

		presentationJob?.cancel()
		presentationJob = null
		_presentationActive.value = false
	}

	fun togglePresentation() {
		if (presentationActive.value) stopPresentation()
		else startPresentation()
	}

	private var shown = true

	/** Not on the screen the slideshow waits, and goes on from the photo that was seen last. */
	fun setShown(shown: Boolean) {
		this.shown = shown
		updatePresentation()
	}

	fun setSettingsVisible(visible: Boolean) {
		_settingsVisible.value = visible
		updatePresentation()
	}

	private fun updatePresentation() {
		// Make sure presentation is stopped when settings are shown
		// but keep the _presentationActive state
		if (settingsVisible.value || !shown) {
			presentationJob?.cancel()
			presentationJob = null
		} else {
			restartPresentation()
		}
	}
}
