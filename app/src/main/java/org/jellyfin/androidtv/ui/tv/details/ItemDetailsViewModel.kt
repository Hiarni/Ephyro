package org.jellyfin.androidtv.ui.tv.details

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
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
import org.jellyfin.androidtv.ui.tv.browse.BrowsePages
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowSpec
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import org.jellyfin.sdk.model.api.TimerInfoDto
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import timber.log.Timber
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/** What a details page was opened for. */
data class DetailArguments(
	val itemId: UUID?,
	/** With a channel the page shows [program] on it, or what is on now. */
	val channelId: UUID? = null,
	val program: BaseItemDto? = null,
	val seriesTimer: SeriesTimerInfoDto? = null,
)

/** Something that happens once. */
sealed interface DetailEvent {
	/** Nothing to show here (anymore): back to the screen before. */
	data object Leave : DetailEvent

	/** Albums and playlists have a page of their own. */
	data class OpenTrackList(val id: UUID) : DetailEvent
	data class Message(@StringRes val text: Int, val argument: String? = null) : DetailEvent

	/** Back from the player: the button to go on with takes the focus, unless it is in the rows. */
	data object FocusPlayback : DetailEvent
	data class Play(val items: List<BaseItemDto>) : DetailEvent
	data class Resume(val item: BaseItemDto) : DetailEvent

	/** The rows depend on something that was changed here. */
	data object ReloadRows : DetailEvent
}

/** The player reports a moment after it closed, and the server needs one to take it over. */
const val DETAIL_RETURN_DELAY_MS = 750L

/** A playback this short before the check may have been reported while the page was already loading. */
private const val PLAYBACK_OVERLAP_MS = 2_000L

/** The server plans the recordings of a changed series anew. */
const val SCHEDULE_DELAY_MS = 1_500L

/**
 * One details page: the title with everything its header needs, the rows it has, and what its buttons do on the server.
 * An answer that comes for a title that is no longer shown is dropped. Knows no screen: it survives the way to the player
 * and back.
 */
@Suppress("TooManyFunctions")
class ItemDetailsViewModel(
	private val arguments: DetailArguments,
	private val server: DetailServer,
	private val refresh: DataRefreshService,
	/** The description of a series recording, made from its options. */
	private val seriesOverview: (SeriesTimerInfoDto) -> String,
	private val now: () -> Instant = Instant::now,
) : ViewModel() {
	private val _state = MutableStateFlow<DetailState?>(null)

	/** Null until the title is there. */
	val state: StateFlow<DetailState?> = _state.asStateFlow()

	private val _schedule = MutableStateFlow<List<BrowseRowSpec>>(emptyList())

	/** The planned recordings of a series, by day; only on the page of a series recording. */
	val schedule: StateFlow<List<BrowseRowSpec>> = _schedule.asStateFlow()

	private val _events = Channel<DetailEvent>(Channel.UNLIMITED)
	val events = _events.receiveAsFlow()

	private var loadedAt: Instant = now()
	private var loadJob: Job? = null
	private var extrasJob: Job? = null
	private var returnJob: Job? = null
	private var scheduleJob: Job? = null
	private var versionJob: Job? = null

	/** Buttons that change something: a second press waits for nothing and is dropped. */
	private val running = HashSet<DetailAction>()

	init {
		load()
	}

	private fun load() {
		loadJob?.cancel()
		loadJob = viewModelScope.launch {
			loadedAt = now()
			val timer = arguments.seriesTimer
			if (timer != null) {
				showTimer(timer)
				return@launch
			}
			val state = attempt("the title") { loadState() }
			when {
				state == null -> _events.trySend(DetailEvent.Leave)
				state.item.type == BaseItemKind.MUSIC_ALBUM || state.item.type == BaseItemKind.PLAYLIST ->
					_events.trySend(DetailEvent.OpenTrackList(state.item.id))

				else -> show(state)
			}
		}
	}

	private suspend fun loadState(): DetailState? {
		val channel = arguments.channelId ?: return arguments.itemId?.let { DetailState(server.item(it), arguments.program) }
		val program = arguments.program ?: server.currentProgram(channel) ?: return null
		return DetailState(server.item(program.id).onChannel(channel, program), program)
	}

	private fun BaseItemDto.onChannel(channel: UUID, program: BaseItemDto) = copy(
		parentId = channel,
		premiereDate = program.startDate,
		startDate = program.startDate,
		endDate = program.endDate,
		runTimeTicks = program.runTimeTicks,
	)

	private fun show(state: DetailState) {
		_state.value = state
		loadExtras(state.item)
	}

	/** The next episode of a series and the one before an episode; the page does not wait for them. */
	private fun loadExtras(item: BaseItemDto) {
		extrasJob?.cancel()
		extrasJob = viewModelScope.launch {
			val series = item.seriesId
			when {
				item.type == BaseItemKind.SERIES -> attempt("the next episode") { NextUp(server.nextUp(item.id)) }
					?.let { answer -> update(item.id) { it.copy(nextUp = answer.item) } }

				item.type == BaseItemKind.EPISODE && series != null -> attempt("the episode before") {
					Previous(server.previousEpisode(series, item.id))
				}?.let { answer -> update(item.id) { it.copy(previous = answer.id) } }
			}
		}
	}

	private class NextUp(val item: BaseItemDto?)
	private class Previous(val id: UUID?)

	/** Changes what is shown, if it is still the title with [id]. */
	private fun update(id: UUID, change: (DetailState) -> DetailState) {
		val state = _state.value ?: return
		if (state.item.id == id) _state.value = change(state)
	}

	/** The screen is shown (again). */
	fun onResumed() {
		if (_state.value == null) return
		returnJob?.cancel()
		returnJob = viewModelScope.launch {
			delay(DETAIL_RETURN_DELAY_MS)
			val state = _state.value ?: return@launch
			when {
				state.seriesTimer != null -> loadSchedule(state.seriesTimer)
				state.program != null -> refreshProgram()
				wasPlayed() && state.item.type != BaseItemKind.MUSIC_ARTIST -> afterPlayback(state)
			}
		}
	}

	private fun wasPlayed(): Boolean {
		val playback = refresh.lastPlayback ?: return false
		return playback.isAfter(loadedAt) || Duration.between(playback, now()).toMillis() < PLAYBACK_OVERLAP_MS
	}

	private suspend fun afterPlayback(state: DetailState) {
		val last = refresh.lastPlayedItem
		val other = last?.takeIf {
			state.item.type == BaseItemKind.EPISODE && it.type == BaseItemKind.EPISODE && it.id != state.item.id
		}
		loadedAt = now()
		if (other != null) {
			// Several episodes in a row: the page goes along. The ones below it in the history do not
			val item = attempt("the last episode") { server.item(other.id) } ?: return
			refresh.lastPlayedItem = null
			show(DetailState(item))
		} else {
			reloadItem()
		}
		_events.trySend(DetailEvent.FocusPlayback)
	}

	/** Loads the title anew; what is known besides stays. */
	private suspend fun reloadItem() {
		val shown = _state.value ?: return
		val item = attempt("the title") { server.item(shown.item.id) } ?: return
		update(item.id) { it.copy(item = item) }
		loadExtras(item)
	}

	/** Changed in the menu of a card that shows the same title. */
	fun onItemChanged(id: UUID) {
		val state = _state.value ?: return
		if (state.item.id == id && state.seriesTimer == null && state.program == null) viewModelScope.launch { reloadItem() }
	}

	fun chooseVersion(index: Int) {
		val state = _state.value ?: return
		val id = state.versions.getOrNull(index)?.id?.toUUIDOrNull() ?: return
		if (index == state.version) return
		versionJob?.cancel()
		versionJob = viewModelScope.launch {
			// Every version is a title of its own with its own position and played mark
			val item = attempt("the version") { server.item(id) } ?: return@launch
			val shown = _state.value ?: return@launch
			if (shown.versions != state.versions) return@launch
			_state.value = shown.copy(item = item, version = index)
		}
	}

	private fun change(action: DetailAction, block: suspend () -> Unit) {
		if (!running.add(action)) return
		viewModelScope.launch {
			try {
				block()
			} finally {
				running.remove(action)
			}
		}
	}

	fun toggleFavorite() = change(DetailAction.FAVORITE) {
		val item = _state.value?.item ?: return@change
		val favorite = item.userData?.isFavorite != true
		val userData = attempt("the favorite") { server.setFavorite(item.id, favorite) } ?: return@change
		setUserData(item.id, userData)
		refresh.lastFavoriteUpdate = now()
	}

	fun togglePlayed() = change(DetailAction.WATCHED) {
		val item = _state.value?.item ?: return@change
		val played = item.userData?.played != true
		val userData = attempt("the played mark") { server.setPlayed(item.id, played) } ?: return@change
		setUserData(item.id, userData)
		// Lists elsewhere load anew on the way back
		refresh.lastPlayback = now()
		when (item.type) {
			BaseItemKind.MOVIE -> refresh.lastMoviePlayback = now()
			BaseItemKind.EPISODE, BaseItemKind.SEASON, BaseItemKind.SERIES -> refresh.lastTvPlayback = now()
			else -> Unit
		}
		// This change is known here, it is no playback to come back from
		loadedAt = now()
		if (item.type == BaseItemKind.SERIES) _state.value?.let { loadExtras(it.item) }
		_events.trySend(DetailEvent.ReloadRows)
	}

	private fun setUserData(id: UUID, userData: UserItemDataDto) =
		update(id) { it.copy(item = it.item.copy(userData = userData)) }

	/** The wide button: goes on with the title, or with the next episode of a series. */
	fun resume() {
		val item = _state.value?.item ?: return
		if (item.type != BaseItemKind.SERIES) {
			_events.trySend(DetailEvent.Resume(item))
			return
		}
		change(DetailAction.RESUME) {
			// Asked again: the known one may have been watched on another device
			val next = attempt("the next episode") { server.nextUp(item.id) }
			_events.trySend(if (next == null) DetailEvent.Message(R.string.msg_video_playback_error) else DetailEvent.Resume(next))
		}
	}

	fun playLocalTrailers() = change(DetailAction.TRAILER) {
		val item = _state.value?.item ?: return@change
		val trailers = attempt("the trailers") { server.localTrailers(item.id) }
		_events.trySend(
			if (trailers.isNullOrEmpty()) DetailEvent.Message(R.string.msg_video_playback_error) else DetailEvent.Play(trailers)
		)
	}

	fun delete() = change(DetailAction.DELETE) {
		val item = _state.value?.item ?: return@change
		if (attempt("the deletion") { server.delete(item.id) } == null) {
			_events.trySend(DetailEvent.Message(R.string.item_deletion_failed, item.name.orEmpty()))
			return@change
		}
		refresh.lastDeletedItemId = item.id
		_events.trySend(DetailEvent.Message(R.string.item_deleted, item.name.orEmpty()))
		_events.trySend(DetailEvent.Leave)
	}

	/** Records the broadcast, or no longer. */
	fun toggleRecording() = change(DetailAction.RECORD) {
		val program = _state.value?.program ?: return@change
		val timer = program.timerId
		record(program, cancel = timer != null) {
			if (timer == null) server.record(program.id) else server.cancelTimer(timer)
		}
	}

	/** Records every broadcast of the series, or no longer. */
	fun toggleSeriesRecording() = change(DetailAction.RECORD_SERIES) {
		val program = _state.value?.program ?: return@change
		val timer = program.seriesTimerId
		record(program, cancel = timer != null) {
			if (timer == null) server.recordSeries(program.id) else server.cancelSeriesTimer(timer)
		}
	}

	private suspend fun record(program: BaseItemDto, cancel: Boolean, request: suspend () -> Unit) {
		if (attempt("the recording") { request() } == null) {
			_events.trySend(DetailEvent.Message(R.string.recording_change_failed))
			return
		}
		if (cancel) refresh.lastDeletedItemId = program.id
		// Which timers there are now only the server knows: a series also plans this broadcast
		refreshProgram()
		_events.trySend(DetailEvent.Message(if (cancel) R.string.msg_recording_cancelled else R.string.msg_set_to_record))
	}

	private suspend fun refreshProgram() {
		val id = _state.value?.program?.id ?: return
		val program = attempt("the broadcast") { server.program(id) } ?: return
		_state.value = _state.value?.takeIf { it.program?.id == id }?.copy(program = program) ?: return
	}

	private val seriesTimerId get() = _state.value?.let { it.seriesTimer?.id ?: it.program?.seriesTimerId }

	/** The options of the series recording as the server has them, null (with a message) when it does not say. */
	suspend fun seriesTimer(): SeriesTimerInfoDto? {
		val id = seriesTimerId ?: return null
		val timer = attempt("the series recording") { server.seriesTimer(id) }
		if (timer == null) _events.trySend(DetailEvent.Message(R.string.recording_change_failed))
		return timer
	}

	fun saveSeriesTimer(timer: SeriesTimerInfoDto) = change(DetailAction.SERIES_SETTINGS) {
		if (attempt("the series recording") { server.saveSeriesTimer(timer) } == null) {
			_events.trySend(DetailEvent.Message(R.string.recording_change_failed))
			return@change
		}
		_events.trySend(DetailEvent.Message(R.string.msg_settings_updated))
		if (_state.value?.seriesTimer == null) return@change
		val saved = attempt("the series recording") { server.seriesTimer(requireNotNull(timer.id)) } ?: timer
		_state.value = timerState(saved)
		delay(SCHEDULE_DELAY_MS)
		loadSchedule(saved)
	}

	fun cancelSeries() = change(DetailAction.CANCEL_SERIES) {
		val timer = _state.value?.seriesTimer?.id ?: return@change
		if (attempt("the series recording") { server.cancelSeriesTimer(timer) } == null) {
			_events.trySend(DetailEvent.Message(R.string.recording_change_failed))
			return@change
		}
		refresh.lastDeletedItemId = timer.toUUIDOrNull()
		_events.trySend(DetailEvent.Message(R.string.msg_recording_cancelled))
		_events.trySend(DetailEvent.Leave)
	}

	private fun showTimer(timer: SeriesTimerInfoDto) {
		if (timer.id?.toUUIDOrNull() == null) {
			_events.trySend(DetailEvent.Leave)
			return
		}
		_state.value = timerState(timer)
		loadSchedule(timer)
	}

	/** A series recording is no title of the server: the header shows one made from it. */
	private fun timerState(timer: SeriesTimerInfoDto) = DetailState(
		item = BaseItemDto(
			id = requireNotNull(timer.id?.toUUIDOrNull()),
			type = BaseItemKind.FOLDER,
			mediaType = MediaType.UNKNOWN,
			seriesTimerId = timer.id,
			name = timer.name,
			overview = seriesOverview(timer),
		),
		seriesTimer = timer,
	)

	private fun loadSchedule(timer: SeriesTimerInfoDto) {
		scheduleJob?.cancel()
		scheduleJob = viewModelScope.launch {
			val timers: List<TimerInfoDto> = attempt("the schedule") { server.timers(requireNotNull(timer.id)) } ?: return@launch
			_schedule.value = BrowsePages.schedule(timers)
		}
	}

	/** Null when the server refuses or does not answer; what is shown stays. */
	private suspend fun <T : Any> attempt(name: String, request: suspend () -> T?): T? = try {
		request()
	} catch (error: CancellationException) {
		throw error
	} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
		Timber.w(error, "Unable to load or change %s of a details page", name)
		null
	}
}
