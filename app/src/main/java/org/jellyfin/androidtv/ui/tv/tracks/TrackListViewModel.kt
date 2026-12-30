package org.jellyfin.androidtv.ui.tv.tracks

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.repository.PlaylistRepository
import org.jellyfin.androidtv.ui.tv.details.DETAIL_RETURN_DELAY_MS
import org.jellyfin.androidtv.util.sdk.SdkPlaybackHelper
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import timber.log.Timber
import java.time.Instant
import java.util.UUID
import kotlin.random.Random

/** What a track list was opened for: the album or playlist [itemId], or the favorite songs of the library [favoritesOf]. */
data class TrackListArguments(val itemId: UUID?, val favoritesOf: UUID? = null)

sealed interface TrackListEvent {
	/** Nothing to show here: back to the screen before. */
	data object Leave : TrackListEvent
	data class Message(@StringRes val text: Int) : TrackListEvent
	data class Play(val items: List<BaseItemDto>, val index: Int, val shuffle: Boolean) : TrackListEvent
	data class Queue(val items: List<BaseItemDto>) : TrackListEvent
}

/** One track list: an album, a playlist or the favorite songs. Knows no screen, so it survives the way to the player. */
class TrackListViewModel(
	private val arguments: TrackListArguments,
	private val server: TrackListServer,
	private val playlists: PlaylistRepository,
	private val refresh: DataRefreshService,
	/** The title the favorite songs of a library are shown under. */
	private val favorites: (UUID) -> BaseItemDto,
	private val random: Random = Random.Default,
	private val now: () -> Instant = Instant::now,
) : ViewModel() {
	private val _state = MutableStateFlow<TrackListState?>(null)

	/** Null until the album or playlist is there; its titles come after it. */
	val state: StateFlow<TrackListState?> = _state.asStateFlow()

	private val _events = Channel<TrackListEvent>(Channel.UNLIMITED)
	val events = _events.receiveAsFlow()

	private var loadedAt: Instant = now()
	private var tracksJob: Job? = null
	private var returnJob: Job? = null
	private var playJob: Job? = null
	private var favoriteJob: Job? = null
	private var editJob: Job? = null

	/** The keys of the lines before the one that is moved was lifted. */
	private var beforeMove: List<String> = emptyList()

	/** Loading was put off by a change, see [holdLoading]. */
	private var loadAgain = false

	/** How many lines stand before the first one the player got, see [playFrom]. */
	var linesBeforeQueue = 0
		private set

	/** The server told whether the user may change the list. */
	private var rightsKnown = false

	init {
		viewModelScope.launch {
			val parent = arguments.favoritesOf
			val item = if (parent != null) favorites(parent)
			else arguments.itemId?.let { id -> attempt("the list", R.string.title_load_failed) { server.item(id) } }
			if (item == null) {
				_events.trySend(TrackListEvent.Leave)
				return@launch
			}
			_state.value = TrackListState(item, isFavorites = parent != null, backdrop = item.takeIf { it.hasBackdrop })
			loadTracks()
			loadRights()
		}
	}

	private suspend fun loadRights() {
		val list = _state.value?.item?.takeIf { it.type == BaseItemKind.PLAYLIST } ?: return
		val editable = attempt("the rights") { playlists.canEdit(list.id) } ?: return
		rightsKnown = true
		_state.value = _state.value?.copy(editable = editable)
	}

	/** Its length and the number of titles. */
	private fun loadHeader() = viewModelScope.launch {
		val list = _state.value?.item ?: return@launch
		attempt("the list") { server.item(list.id) }?.let { item -> _state.value = _state.value?.copy(item = item) }
	}

	private val BaseItemDto.hasBackdrop get() = !backdropImageTags.isNullOrEmpty()

	private fun loadTracks() {
		tracksJob?.cancel()
		tracksJob = viewModelScope.launch {
			editJob?.join()
			val list = _state.value ?: return@launch
			val start = now()
			val items = attempt("the titles") {
				if (list.isFavorites) server.favoriteSongs(list.item.id) else server.tracks(list.item)
			}
			val state = _state.value ?: return@launch
			if (items == null) {
				if (state.tracks.isEmpty()) _events.trySend(TrackListEvent.Message(R.string.server_connection_failed))
				_state.value = state.copy(loaded = true)
				return@launch
			}
			// Without an answer the next return tries again
			loadedAt = start
			_state.value = state.copy(
				tracks = tracksOf(items),
				loaded = true,
				// The picture stays when the list is loaded again
				backdrop = state.backdrop ?: items.randomOrNull(random) ?: state.item,
			)
		}
	}

	/** The screen is shown (again). */
	fun onResumed() {
		if (_state.value?.loaded != true) return
		returnJob?.cancel()
		returnJob = viewModelScope.launch {
			// The player reports a moment after it closed
			delay(DETAIL_RETURN_DELAY_MS)
			val state = _state.value ?: return@launch
			val playedVideo = refresh.lastPlayback?.isAfter(loadedAt) == true && state.tracks.any { it.item.mediaType == MediaType.VIDEO }
			val isPlaylist = state.item.type == BaseItemKind.PLAYLIST
			val added = isPlaylist && refresh.lastPlaylistAddition?.isAfter(loadedAt) == true
			// Songs show nothing that a playback changes, and the favorite ones would come in another order
			if (state.tracks.isEmpty() || playedVideo || added) loadTracks()
			if (added) loadHeader()
			if (isPlaylist && !rightsKnown) loadRights()
		}
	}

	/** The screen is left: what was pressed there does not start the player on the way back. */
	fun onPaused() {
		playJob?.cancel()
		cancelMove()
	}

	/** Favorite or played was changed in the menu of a line. */
	fun onItemChanged(id: UUID) {
		val state = _state.value ?: return
		if (state.tracks.none { it.item.id == id }) return
		viewModelScope.launch {
			val item = attempt("a title") { server.item(id) } ?: return@launch
			val shown = _state.value ?: return@launch
			val gone = shown.isFavorites && item.userData?.isFavorite != true && item.userData?.likes != true
			_state.value = shown.copy(
				tracks = if (gone) shown.tracks.filter { it.item.id != id }
				// Only the list itself names the entry a title has on it
				else shown.tracks.map { if (it.item.id == id) it.copy(item = item.copy(playlistItemId = it.item.playlistItemId)) else it }
			)
		}
	}

	/** Lifts the line [track]: [moveBy] moves it, [dropMoved] leaves it where it is then. */
	fun startMove(track: Track) {
		val state = _state.value ?: return
		if (!state.canMove(track)) return
		// The place of a line counts from the order the server has
		if (editJob?.isActive == true) {
			_events.trySend(TrackListEvent.Message(R.string.playlist_change_failed))
			return
		}
		holdLoading()
		beforeMove = state.tracks.map { it.key }
		_state.value = state.copy(moving = track.key)
	}

	fun moveBy(lines: Int) {
		val state = _state.value ?: return
		val key = state.moving ?: return
		_state.value = state.copy(tracks = movedTrack(state.tracks, key, lines))
	}

	fun cancelMove() {
		val state = _state.value?.takeIf { it.moving != null } ?: return
		_state.value = state.copy(tracks = state.tracks.inOrder(beforeMove), moving = null)
		goOnLoading()
	}

	fun dropMoved() {
		val state = _state.value ?: return
		val key = state.moving ?: return
		_state.value = state.copy(moving = null)
		val before = beforeMove
		val index = state.tracks.indexOfFirst { it.key == key }
		val entry = state.tracks.getOrNull(index)?.item?.playlistItemId
		if (entry == null || before.getOrNull(index) == key) return goOnLoading()
		edit(undo = { it.inOrder(before) }) { playlists.move(state.item.id, entry, index) }
	}

	/** Takes [track] off the playlist; a title that is on it twice goes with both lines, the server cannot tell them apart. */
	fun remove(track: Track) {
		val list = _state.value?.takeIf { it.editable && it.moving == null } ?: return
		val entry = track.item.playlistItemId ?: return
		edit {
			playlists.remove(list.item.id, entry)
			_state.value = _state.value?.let { state -> state.copy(tracks = state.tracks.filter { it.item.playlistItemId != entry }) }
			loadHeader()
		}
	}

	/** One change after the other. When one fails it is taken back by [undo], and the list is loaded as the server has it. */
	private fun edit(undo: (List<Track>) -> List<Track> = { it }, change: suspend () -> Unit) {
		val before = editJob
		holdLoading()
		editJob = viewModelScope.launch {
			before?.join()
			if (attempt("the playlist", R.string.playlist_change_failed, change) == null) {
				_state.value = _state.value?.let { it.copy(tracks = undo(it.tracks)) }
				loadAgain = true
			}
			goOnLoading()
		}
	}

	/** What the server answered before a change must not undo it on the screen: it is asked again afterwards, by [goOnLoading]. */
	private fun holdLoading() {
		if (tracksJob?.isActive == true || returnJob?.isActive == true) loadAgain = true
		tracksJob?.cancel()
		returnJob?.cancel()
	}

	private fun goOnLoading() {
		if (!loadAgain) return
		loadAgain = false
		loadTracks()
	}

	fun toggleFavorite() {
		if (favoriteJob?.isActive == true) return
		favoriteJob = viewModelScope.launch {
			val item = _state.value?.item ?: return@launch
			val userData = attempt("the favorite", R.string.favorite_change_failed) { server.setFavorite(item.id, item.userData?.isFavorite != true) } ?: return@launch
			_state.value = _state.value?.let { it.copy(item = it.item.copy(userData = userData)) }
			refresh.lastFavoriteUpdate = now()
		}
	}

	/** Plays the list from the line [index] on. */
	fun play(index: Int = 0, shuffle: Boolean = false) = withTracks { playFrom(it, index, shuffle) }

	/** The player takes [SdkPlaybackHelper.ITEM_QUERY_LIMIT] titles: of a longer list those from the line [index] on, or the last ones. */
	private fun playFrom(items: List<BaseItemDto>, index: Int, shuffle: Boolean = false): TrackListEvent.Play {
		val line = index.coerceIn(items.indices)
		val first = minOf(line, items.size - SdkPlaybackHelper.ITEM_QUERY_LIMIT).coerceAtLeast(0)
		linesBeforeQueue = first
		return TrackListEvent.Play(items.drop(first).take(SdkPlaybackHelper.ITEM_QUERY_LIMIT), line - first, shuffle)
	}

	/** Goes on with a playlist where the user stopped, everything else plays from the beginning. */
	fun resume() = withTracks { items ->
		playFrom(items, _state.value?.let(TrackListActions::resumeIndex) ?: 0)
	}

	/** Adds the whole list to the music queue. */
	fun queue() = withTracks { TrackListEvent.Queue(it.take(SdkPlaybackHelper.ITEM_QUERY_LIMIT)) }

	/** The buttons are there before the titles: what is pressed that early happens once they are known. */
	private fun withTracks(event: (List<BaseItemDto>) -> TrackListEvent) {
		if (playJob?.isActive == true) return
		playJob = viewModelScope.launch {
			tracksJob?.join()
			val items = _state.value?.tracks.orEmpty().map { it.item }
			_events.trySend(if (items.isEmpty()) TrackListEvent.Message(R.string.msg_no_playable_items) else event(items))
		}
	}

	/** Null when the server refuses or does not answer; what is shown stays. [message] tells the user. */
	private suspend fun <T : Any> attempt(name: String, @StringRes message: Int? = null, request: suspend () -> T?): T? = try {
		request()
	} catch (error: CancellationException) {
		throw error
	} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
		Timber.w(error, "Unable to load or change %s of a track list", name)
		message?.let { _events.trySend(TrackListEvent.Message(it)) }
		null
	}
}
