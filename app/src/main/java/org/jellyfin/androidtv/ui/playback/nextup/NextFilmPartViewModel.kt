package org.jellyfin.androidtv.ui.playback.nextup

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.data.repository.onWatchlist
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.itemhandling.itemsToPlay
import org.jellyfin.androidtv.ui.playback.PlaybackLauncher
import org.jellyfin.androidtv.ui.tv.details.resumePosition
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import timber.log.Timber
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class NextFilmPartViewModel(
	private val api: ApiClient,
	private val mutations: ItemMutationRepository,
	private val playbackHelper: PlaybackHelper,
	private val playbackLauncher: PlaybackLauncher,
	private val userPreferences: UserPreferences,
) : ViewModel() {
	private val _film = MutableStateFlow<BaseItemDto?>(null)
	val film = _film.asStateFlow()

	private val _close = MutableStateFlow(false)

	/** There is nothing to show: the page closes. */
	val close = _close.asStateFlow()

	private val _messages = MutableSharedFlow<Int>(extraBufferCapacity = 1)
	val messages = _messages.asSharedFlow()

	private var starting: Job? = null
	private var marking: Job? = null

	fun load(id: UUID) {
		if (_film.value?.id == id) return
		viewModelScope.launch {
			try {
				_film.value = withContext(Dispatchers.IO) { api.userLibraryApi.getItem(id).content }
			} catch (error: ApiClientException) {
				Timber.w(error, "Unable to load the next part $id")
				_close.value = true
			}
		}
	}

	/** Starts the film in place of this page, where it was left if it was started before. [here]: the page is still on show. */
	fun play(context: Context, here: () -> Boolean) {
		val film = _film.value ?: return
		if (starting?.isActive == true) return
		starting = viewModelScope.launch {
			val preroll = (userPreferences[UserPreferences.resumeSubtractDuration].toIntOrNull() ?: 0).seconds
			val position = resumePosition(film, preroll)
			val items = playbackHelper.itemsToPlay(context, film, allowIntros = position == Duration.ZERO)
			when {
				!here() -> Unit
				items.isNullOrEmpty() -> _messages.tryEmit(R.string.msg_no_playable_items)
				else -> playbackLauncher.launch(context, items, position.inWholeMilliseconds.toInt(), replace = true)
			}
		}
	}

	fun toggleWatchlist() {
		val film = _film.value ?: return
		if (marking?.isActive == true) return
		marking = viewModelScope.launch {
			try {
				val userData = mutations.setWatchlist(film.id, !film.userData.onWatchlist)
				_film.value = film.copy(userData = userData)
			} catch (error: ApiClientException) {
				Timber.w(error, "Unable to change the watchlist")
				_messages.tryEmit(R.string.watchlist_change_failed)
			}
		}
	}
}
