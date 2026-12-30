package org.jellyfin.androidtv.ui.tv.details

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.repository.ItemAhead
import org.jellyfin.androidtv.data.repository.onWatchlist
import org.jellyfin.androidtv.data.repository.ExternalPlayer
import org.jellyfin.androidtv.ui.tv.browse.BrowsePages
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowSpec
import org.jellyfin.androidtv.ui.tv.rows.ROW_RETRY_DELAYS_MS
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import org.jellyfin.sdk.model.api.TimerInfoDto
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import timber.log.Timber
import java.net.HttpURLConnection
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

	/** The button to go on with came late: it takes the focus from the play button, if that still has it. */
	data object OfferResume : DetailEvent
	data class Play(val items: List<BaseItemDto>) : DetailEvent
	data class Resume(val item: BaseItemDto, val player: ExternalPlayer? = null) : DetailEvent

	/** The rows depend on something that was changed here. */
	data object ReloadRows : DetailEvent
}

/** The answer of the server about a file; [playback] is null when it gave none. */
data class PlaybackAnswer(val playback: FilePlayback?)

/** The player reports a moment after it closed, and the server needs one to take it over. */
const val DETAIL_RETURN_DELAY_MS = 750L

/**
 * The shown position counts this long, then the server is asked before a start: it does not tell while another device plays, only at the end.
 */
private val KNOWN_FOR: Duration = Duration.ofMinutes(1)

/** A start waits this long at most for the position on the server. */
private const val START_WAIT_MS = 2_000L

/** Several changes in a row are one. */
private const val CHANGE_DEBOUNCE_MS = 500L

/** How often a title is loaded again because it was changed here meanwhile. */
private const val RELOAD_ATTEMPTS = 3

/** What has a position to go on from. */
private val WITH_POSITION = setOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE, BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO, BaseItemKind.RECORDING)

/** A playback this short before the check may have been reported while the page was already loading. */
private const val PLAYBACK_OVERLAP_MS = 2_000L

/** The server plans the recordings of a changed series anew. */
const val SCHEDULE_DELAY_MS = 1_500L

/** How often a broadcast is asked for after its recording was changed. */
private const val PROGRAM_ATTEMPTS = 3
private const val PROGRAM_RETRY_MS = 1_000L

/** Without its seasons a series has nothing to choose from: asked for again after these times. */
private val SEASONS_RETRY_MS = listOf(2_000L, 5_000L, 15_000L, 30_000L)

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
	/** The title may be there already: its card had the focus. */
	private val ahead: ItemAhead? = null,
	private val now: () -> Instant = Instant::now,
) : ViewModel() {
	private val _state = MutableStateFlow<DetailState?>(null)

	/** Null until the title is there. */
	val state: StateFlow<DetailState?> = _state.asStateFlow()

	private val _schedule = MutableStateFlow<List<BrowseRowSpec>>(emptyList())

	/** The planned recordings of a series, by day; only on the page of a series recording. */
	val schedule: StateFlow<List<BrowseRowSpec>> = _schedule.asStateFlow()

	private val _playback = MutableStateFlow<Map<String, PlaybackAnswer>>(emptyMap())

	/** How this device would play the versions, by the id of their file; missing while the server is asked. */
	val playback: StateFlow<Map<String, PlaybackAnswer>> = _playback.asStateFlow()

	private val _chosenTab = MutableStateFlow<String?>(null)

	/** The tab of a series the user went to; null as long as the page follows the next episode. */
	val chosenTab: StateFlow<String?> = _chosenTab.asStateFlow()

	private val _events = Channel<DetailEvent>(Channel.UNLIMITED)
	val events = _events.receiveAsFlow()

	private var loadedAt: Instant = now()

	/** When the server was asked for what is shown of the title. */
	private var checkedAt: Instant = loadedAt

	/** When the server was asked for the next episode that is shown. */
	private var nextUpAskedAt: Instant = loadedAt
	private var loadJob: Job? = null
	private var extrasJob: Job? = null
	private var returnJob: Job? = null

	/** Reloads what changes on the server while the page is [visible]. */
	private var followJob: Job? = null
	private var visible = false
	private var scheduleJob: Job? = null
	private var versionJob: Job? = null
	private var playbackJob: Job? = null

	/** Something that starts the player once the server answered. */
	private var playJob: Job? = null

	/** Buttons that change something: a second press waits for nothing and is dropped. */
	private val running = HashSet<DetailAction>()

	init {
		load()
	}

	private fun load() {
		loadJob?.cancel()
		loadJob = viewModelScope.launch {
			loadedAt = now()
			checkedAt = loadedAt
			// What was played before belongs to another page
			refresh.lastPlayedItem = null
			val timer = arguments.seriesTimer
			if (timer != null) {
				showTimer(timer)
				return@launch
			}
			val known = if (arguments.channelId == null) arguments.itemId?.let { ahead?.take(it) } else null
			if (known != null) {
				val state = DetailState(known.item, arguments.program)
				if (!known.fresh) checkedAt = Instant.EPOCH
				show(state)
				if (!known.fresh) checkItem(state)
				return@launch
			}
			val state = attempt("the title", R.string.title_load_failed) { loadState() }
			when {
				state == null -> _events.trySend(DetailEvent.Leave)
				state.item.type == BaseItemKind.MUSIC_ALBUM || state.item.type == BaseItemKind.PLAYLIST ->
					_events.trySend(DetailEvent.OpenTrackList(state.item.id))

				else -> show(state)
			}
		}
	}

	/** The title [id] from the server, at the position it was stopped here if the server does not know that yet. */
	private suspend fun itemNow(id: UUID): BaseItemDto {
		val asked = now()
		return refresh.withOwnPosition(server.item(id), asked, now())
	}

	private suspend fun nextUpNow(series: UUID): BaseItemDto? {
		val asked = now()
		return server.nextUp(series)?.let { refresh.withOwnPosition(it, asked, now()) }
	}

	/** What was shown at once may have changed on the server; nothing happens when it did not, or the user changed it here. */
	private suspend fun checkItem(shown: DetailState) {
		val start = now()
		val item = attempt("the title") { itemNow(shown.item.id) } ?: return
		val state = _state.value ?: return
		if (state.item !== shown.item) return
		checkedAt = start
		if (item != shown.item) _state.value = state.with(item)
	}

	private suspend fun loadState(): DetailState? {
		val channel = arguments.channelId ?: return arguments.itemId?.let { DetailState(itemNow(it), arguments.program) }
		val program = arguments.program ?: server.currentProgram(channel) ?: return null
		val item = try {
			server.item(program.id)
		} catch (error: InvalidStatusException) {
			// A recording the guide does not know (anymore): what its timer says is all there is, enough to cancel it
			if (error.status != HttpURLConnection.HTTP_NOT_FOUND || program.timerId == null) throw error
			program
		}
		return DetailState(item.onChannel(channel, program), program)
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
		loadExtras(state.title)
	}

	fun chooseTab(key: String?) {
		_chosenTab.value = key
	}

	/** The next episode and the seasons of a series, and the one before an episode; the page does not wait for them. */
	private fun loadExtras(item: BaseItemDto) {
		extrasJob?.cancel()
		extrasJob = viewModelScope.launch {
			val series = item.seriesId
			when {
				item.type == BaseItemKind.SERIES -> {
					val seasons = async { attempt("the seasons") { server.seasons(item.id) } }
					val start = now()
					attempt("the next episode") { NextUp(nextUpNow(item.id)) }?.let { answer ->
						nextUpAskedAt = start
						showNextUp(item.id, answer.item)
					}
					// After the next episode, which says with which season the page starts
					showSeasons(item.id, seasons.await())
				}

				item.type == BaseItemKind.EPISODE && series != null -> attempt("the episode before") {
					Previous(server.previousEpisode(series, item.id))
				}?.let { answer -> update(item.id) { it.copy(previous = answer.id) } }
			}
		}
	}

	private suspend fun showSeasons(series: UUID, first: List<BaseItemDto>?) {
		if (first != null) return update(series) { it.copy(seasonList = first) }
		// The rest of the page does not wait for them
		update(series) { it.copy(seasonList = it.seasonList.orEmpty()) }
		for (pause in SEASONS_RETRY_MS) {
			delay(pause)
			val seasons = attempt("the seasons") { server.seasons(series) } ?: continue
			return update(series) { it.copy(seasonList = seasons) }
		}
	}

	private fun showNextUp(series: UUID, episode: BaseItemDto?) {
		val before = _state.value ?: return
		update(series) { it.copy(nextUp = episode, nextUpKnown = true) }
		val after = _state.value ?: return
		if (!DetailActions.canResume(before) && DetailActions.canResume(after)) _events.trySend(DetailEvent.OfferResume)
	}

	private class NextUp(val item: BaseItemDto?)
	private class Previous(val id: UUID?)

	/** Changes what is shown, if it is still the title (or its version) with [id]. */
	private fun update(id: UUID, change: (DetailState) -> DetailState) {
		val state = _state.value ?: return
		if (state.item.id == id || state.title.id == id) _state.value = change(state)
	}

	/** The screen is left: what was pressed there does not start the player on the way back. */
	fun onPaused() {
		playJob?.cancel()
		followJob?.cancel()
		visible = false
	}

	/** The screen is shown (again), and follows what changes on the server until it is left. */
	fun onResumed() {
		visible = true
		followJob?.cancel()
		if (_state.value == null) {
			follow()
			return
		}
		if (_playback.value.isNotEmpty()) loadPlayback()
		returnJob?.cancel()
		returnJob = viewModelScope.launch {
			delay(DETAIL_RETURN_DELAY_MS)
			val state = _state.value ?: return@launch
			when {
				state.seriesTimer != null -> loadSchedule(state.seriesTimer)
				state.program != null -> refreshProgram()
				wasPlayed() && state.item.type != BaseItemKind.MUSIC_ARTIST -> {
					refresh.awaitPlaybackReported()
					afterPlayback(_state.value ?: return@launch)
				}
				// The server did not answer for a while: the page would stay without episodes
				state.title.type == BaseItemKind.SERIES && state.seasonList?.isEmpty() == true -> loadExtras(state.title)
			}
			follow()
		}
	}

	/** Watched further or marked on another device, or the server only now knows the playback that ended here. */
	private fun follow() {
		followJob?.cancel()
		if (!visible) return
		followJob = viewModelScope.launch {
			// The first time the title is still on its way
			val state = _state.first { it != null } ?: return@launch
			if (state.seriesTimer != null || state.program != null) return@launch
			refresh.userDataUpdates.collectLatest {
				if (!mayHaveChanged()) return@collectLatest
				delay(CHANGE_DEBOUNCE_MS)
				untilAnswered { reloadItem(onlyChanged = true) }
			}
		}
	}

	private fun mayHaveChanged(): Boolean {
		val state = _state.value ?: return false
		return refresh.mayHaveChanged(setOf(state.item.id, state.title.id), checkedAt)
	}

	/** Tries [request] again after a while as long as it fails; the page may be left meanwhile. */
	private suspend fun untilAnswered(request: suspend () -> Boolean) {
		for (pause in ROW_RETRY_DELAYS_MS) {
			if (request()) return
			delay(pause)
			// The next return asks again
			if (!visible) return
		}
		request()
	}

	private fun wasPlayed(): Boolean {
		val playback = refresh.lastPlayback ?: return false
		return playback.isAfter(loadedAt) || Duration.between(playback, now()).toMillis() < PLAYBACK_OVERLAP_MS
	}

	private suspend fun afterPlayback(state: DetailState) {
		val last = refresh.lastPlayedItem
		val other = last?.takeIf {
			state.item.type == BaseItemKind.EPISODE && it.type == BaseItemKind.EPISODE &&
				it.id != state.item.id && it.id != state.title.id
		}
		var focused = false
		untilAnswered {
			val start = now()
			val answered = if (other == null) reloadItem() else {
				// Several episodes in a row: the page goes along. The ones below it in the history do not
				attempt("the last episode") { itemNow(other.id) }?.let { item ->
					show(DetailState(item))
					checkedAt = start
				} != null
			}
			// Without an answer the next return tries again
			if (answered) loadedAt = start
			if (!focused && (answered || other == null)) {
				focused = true
				// Maybe the next one is playing already, the return from there needs it
				if (refresh.lastPlayedItem === last) refresh.lastPlayedItem = null
				_events.trySend(DetailEvent.FocusPlayback)
			}
			answered
		}
	}

	/** Loads the title anew; what is known besides stays. [onlyChanged]: nothing happens when it is the same. */
	private suspend fun reloadItem(onlyChanged: Boolean = false): Boolean {
		repeat(RELOAD_ATTEMPTS) {
			val shown = _state.value ?: return false
			val start = now()
			val item = attempt("the title") { itemNow(shown.item.id) } ?: return false
			val state = _state.value?.takeIf { it.item.id == item.id } ?: return true
			// Changed here while the answer was on its way, it may not know of that yet
			if (state.item !== shown.item) return@repeat
			checkedAt = start
			// An episode watched halfway changes what is next, not the series itself
			if (!onlyChanged || item != shown.item || item.type == BaseItemKind.SERIES) show(state.with(item))
			return true
		}
		return true
	}

	/** Changed in the menu of a card: this title itself, or on the page of a series maybe one of its episodes. */
	fun onItemChanged(id: UUID) {
		val state = _state.value ?: return
		val concerned = state.item.id == id || state.item.type == BaseItemKind.SERIES
		if (concerned && state.seriesTimer == null && state.program == null) viewModelScope.launch { reloadItem() }
	}

	fun chooseVersion(index: Int) {
		val state = _state.value ?: return
		val id = state.versions.getOrNull(index)?.id?.toUUIDOrNull() ?: return
		if (index == state.version) return
		versionJob?.cancel()
		versionJob = viewModelScope.launch {
			// Every version is a title of its own with its own position and played mark
			val start = now()
			val item = attempt("the version", R.string.title_load_failed) { itemNow(id) } ?: return@launch
			val shown = _state.value ?: return@launch
			if (shown.versions != state.versions) return@launch
			_state.value = shown.copy(item = item, version = index)
			checkedAt = start
		}
	}

	/** Asks how the files would play, for the technical details; again after a return, as settings may have changed it. */
	fun loadPlayback() {
		val state = _state.value ?: return
		playbackJob?.cancel()
		playbackJob = viewModelScope.launch {
			for (id in state.versions.mapNotNull { it.id }) {
				val answer = PlaybackAnswer(attempt("the playback") { server.playback(state.title, id) })
				_playback.value += id to answer
			}
		}
	}

	private fun change(action: DetailAction, block: suspend () -> Unit): Job? {
		if (!running.add(action)) return null
		// At once: cancelled before it started, it would never give the action free again
		return viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
			try {
				block()
			} finally {
				running.remove(action)
			}
		}
	}

	private fun run(action: DetailAction, block: suspend () -> Unit) {
		change(action, block)
	}

	fun toggleFavorite(): Unit = run(DetailAction.FAVORITE) {
		val item = _state.value?.item ?: return@run
		val favorite = item.userData?.isFavorite != true
		val userData = attempt("the favorite", R.string.favorite_change_failed) { server.setFavorite(item.id, favorite) } ?: return@run
		setUserData(item.id, userData)
		refresh.userDataChanged(listOf(item.id), now())
		refresh.lastFavoriteUpdate = now()
	}

	fun toggleWatchlist(): Unit = run(DetailAction.WATCHLIST) {
		// The title, whichever version is chosen: the other versions are in no list of the server
		val title = _state.value?.title ?: return@run
		val marked = !title.userData.onWatchlist
		val userData = attempt("the watchlist", R.string.watchlist_change_failed) { server.setWatchlist(title.id, marked) } ?: return@run
		setUserData(title.id, userData)
		refresh.userDataChanged(listOf(title.id), now())
		refresh.lastFavoriteUpdate = now()
	}

	fun togglePlayed(): Unit = run(DetailAction.WATCHED) {
		val item = _state.value?.item ?: return@run
		val played = item.userData?.played != true
		val userData = attempt("the played mark", R.string.played_change_failed) { server.setPlayed(item.id, played) } ?: return@run
		refresh.forgetPosition(item.id)
		setUserData(item.id, userData)
		refresh.userDataChanged(listOf(item.id), now())
		// Lists elsewhere load anew on the way back
		refresh.lastPlayback = now()
		when (item.type) {
			BaseItemKind.MOVIE -> refresh.lastMoviePlayback = now()
			BaseItemKind.EPISODE, BaseItemKind.SEASON, BaseItemKind.SERIES -> refresh.lastTvPlayback = now()
			else -> Unit
		}
		// This change is known here, it is no playback to come back from
		loadedAt = now()
		checkedAt = loadedAt
		if (item.type == BaseItemKind.SERIES) _state.value?.let { loadExtras(it.title) }
		_events.trySend(DetailEvent.ReloadRows)
	}

	private fun setUserData(id: UUID, userData: UserItemDataDto) =
		update(id) {
			when (id) {
				it.item.id -> it.with(it.item.copy(userData = userData))
				// Another version is chosen by now
				else -> it.copy(title = it.title.copy(userData = userData))
			}
		}

	/**
	 * Whether the position on the server may be another one than the page shows: just played here, or watched further on
	 * another device. A start from the shown one would replace it.
	 */
	fun mayHaveGoneOn(): Boolean {
		val state = _state.value ?: return false
		if (state.program != null || state.item.type !in WITH_POSITION) return false
		return refresh.lastPlayback?.isAfter(checkedAt) == true || mayHaveChanged() ||
			Duration.between(checkedAt, now()) > KNOWN_FOR
	}

	/** [item] as the server has it now, or as it is known here when the server does not know yet or takes too long. */
	private suspend fun latest(item: BaseItemDto): BaseItemDto {
		val start = now()
		val answer = withTimeoutOrNull(START_WAIT_MS) {
			refresh.awaitPlaybackReported(START_WAIT_MS / 2)
			attempt("the position") { itemNow(item.id) }
		} ?: return refresh.withOwnPosition(_state.value?.item?.takeIf { it.id == item.id } ?: item, checkedAt, now())
		val state = _state.value
		if (state?.item === item) {
			checkedAt = start
			_state.value = state.with(answer)
		}
		return answer
	}

	/** The wide button: goes on with the title, or with the next episode of a series. In [player] when another app is to play it. */
	fun resume(player: ExternalPlayer? = null) {
		val item = _state.value?.item ?: return
		if (item.type != BaseItemKind.SERIES) {
			if (!mayHaveGoneOn()) _events.trySend(DetailEvent.Resume(item, player))
			else playJob = change(DetailAction.RESUME) { _events.trySend(DetailEvent.Resume(latest(item), player)) } ?: playJob
			return
		}
		playJob = change(DetailAction.RESUME) {
			val known = _state.value?.nextUp
			// Asked again: the known one may have been watched on another device
			val request: suspend () -> NextUp = {
				refresh.awaitPlaybackReported(START_WAIT_MS / 2)
				NextUp(attempt("the next episode") { nextUpNow(item.id) })
			}
			// Another episode was watched since, or this one to its end: only the server knows which one is next
			val certain = known != null && refresh.stoppedUnknown(nextUpAskedAt, now()).let { stopped ->
				stopped == null || stopped == known.id && hasPosition(refresh.withOwnPosition(known, nextUpAskedAt, now()))
			}
			val answer = if (certain) withTimeoutOrNull(START_WAIT_MS) { request() } else request()
			val next = if (answer != null) answer.item else known?.let { refresh.withOwnPosition(it, nextUpAskedAt, now()) }
			_events.trySend(if (next == null) DetailEvent.Message(R.string.msg_video_playback_error) else DetailEvent.Resume(next))
		} ?: playJob
	}

	private fun hasPosition(item: BaseItemDto) = (item.userData?.playbackPositionTicks ?: 0L) > 0L

	fun playLocalTrailers() {
		playJob = change(DetailAction.TRAILER) {
			val item = _state.value?.title ?: return@change
			val trailers = attempt("the trailers") { server.localTrailers(item.id) }
			_events.trySend(
				if (trailers.isNullOrEmpty()) DetailEvent.Message(R.string.msg_video_playback_error) else DetailEvent.Play(trailers)
			)
		} ?: playJob
	}

	/** Deletes [item], the title the user agreed to: the page may have gone on to another episode since. */
	fun delete(item: BaseItemDto): Unit = run(DetailAction.DELETE) {
		if (attempt("the deletion") { server.delete(item.id) } == null) {
			_events.trySend(DetailEvent.Message(R.string.item_deletion_failed, item.name.orEmpty()))
			return@run
		}
		refresh.lastDeletedItemId = item.id
		_events.trySend(DetailEvent.Message(R.string.item_deleted, item.name.orEmpty()))
		if (_state.value?.item?.id == item.id) _events.trySend(DetailEvent.Leave)
	}

	/** Records the broadcast, or no longer. */
	fun toggleRecording(): Unit = run(DetailAction.RECORD) {
		val program = _state.value?.program ?: return@run
		val timer = program.timerId
		record(program, cancel = timer != null) {
			if (timer == null) server.record(program.id) else server.cancelTimer(timer)
		}
	}

	/** Records every broadcast of the series. */
	fun recordSeries(): Unit = run(DetailAction.RECORD_SERIES) {
		val program = _state.value?.program?.takeIf { it.seriesTimerId == null } ?: return@run
		record(program, cancel = false) { server.recordSeries(program.id) }
	}

	/** Ends the recording of the series the user was asked about, whatever the page shows by now. */
	fun cancelSeriesRecording(timer: String): Unit = run(DetailAction.RECORD_SERIES) {
		val program = _state.value?.program ?: return@run
		record(program, cancel = true) { server.cancelSeriesTimer(timer) }
	}

	private suspend fun record(program: BaseItemDto, cancel: Boolean, request: suspend () -> Unit) {
		if (attempt("the recording") { request() } == null) {
			_events.trySend(DetailEvent.Message(R.string.recording_change_failed))
			return
		}
		refresh.recordingChanged(program.id, cancel)
		_events.trySend(DetailEvent.Message(if (cancel) R.string.msg_recording_cancelled else R.string.msg_set_to_record))
		// Which timers there are now only the server knows: a series also plans this broadcast. The button waits for it, a
		// press on the old state would do the wrong thing
		repeat(PROGRAM_ATTEMPTS) { attempt ->
			if (attempt > 0) delay(PROGRAM_RETRY_MS)
			if (refreshProgram()) return
		}
	}

	private suspend fun refreshProgram(): Boolean {
		val id = _state.value?.program?.id ?: return true
		val program = attempt("the broadcast") { server.program(id) } ?: return false
		_state.value?.takeIf { it.program?.id == id }?.let { _state.value = it.copy(program = program) }
		return true
	}

	private val seriesTimerId get() = _state.value?.let { it.seriesTimer?.id ?: it.program?.seriesTimerId }

	/** The options of the series recording as the server has them, null (with a message) when it does not say. */
	suspend fun seriesTimer(): SeriesTimerInfoDto? {
		val id = seriesTimerId ?: return null
		val timer = attempt("the series recording") { server.seriesTimer(id) }
		if (timer == null) _events.trySend(DetailEvent.Message(R.string.recording_change_failed))
		return timer
	}

	fun saveSeriesTimer(timer: SeriesTimerInfoDto): Unit = run(DetailAction.SERIES_SETTINGS) {
		if (attempt("the series recording") { server.saveSeriesTimer(timer) } == null) {
			_events.trySend(DetailEvent.Message(R.string.recording_change_failed))
			return@run
		}
		_events.trySend(DetailEvent.Message(R.string.msg_settings_updated))
		if (_state.value?.seriesTimer == null) return@run
		val saved = attempt("the series recording") { server.seriesTimer(requireNotNull(timer.id)) } ?: timer
		_state.value = timerState(saved)
		delay(SCHEDULE_DELAY_MS)
		loadSchedule(saved)
	}

	fun cancelSeries(): Unit = run(DetailAction.CANCEL_SERIES) {
		val timer = _state.value?.seriesTimer?.id ?: return@run
		if (attempt("the series recording") { server.cancelSeriesTimer(timer) } == null) {
			_events.trySend(DetailEvent.Message(R.string.recording_change_failed))
			return@run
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

	/** Null when the server refuses or does not answer; what is shown stays. [message] tells the user. */
	private suspend fun <T : Any> attempt(name: String, @StringRes message: Int? = null, request: suspend () -> T?): T? = try {
		request()
	} catch (error: CancellationException) {
		throw error
	} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
		Timber.w(error, "Unable to load or change %s of a details page", name)
		message?.let { _events.trySend(DetailEvent.Message(it)) }
		null
	}
}
