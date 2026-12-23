package org.jellyfin.androidtv.ui.tv.guide

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.ui.livetv.LiveTvRepository
import org.jellyfin.androidtv.ui.livetv.PROGRAM_CHANNEL_BATCH
import org.jellyfin.androidtv.ui.tv.details.DetailServer
import org.jellyfin.androidtv.ui.tv.details.SCHEDULE_DELAY_MS
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import timber.log.Timber
import java.time.Instant
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.coroutines.CoroutineContext

/** The header follows once the selection rests. */
private const val DETAIL_DELAY_MS = 300L

/** The guide starts at the minute it was opened: older than this it is loaded anew. */
private const val MAX_AGE_MINUTES = 30L

/** Rows beyond the visible ones whose programs are loaded ahead. */
private const val ROWS_AHEAD = 15

/** How often a program is asked for after its recording was changed. */
private const val PROGRAM_ATTEMPTS = 3
private const val PROGRAM_RETRY_MS = 1_000L

enum class GuideStatus { LOADING, READY, EMPTY, UNREACHABLE }

@Immutable
data class GuideState(
	val window: GuideWindow,
	val options: GuideOptions,
	val rows: List<GuideRow> = emptyList(),
	/** All channels, also those a filter leaves out. */
	val channels: Int = 0,
	val status: GuideStatus = GuideStatus.LOADING,
	/** Shows a later time than now. */
	val ahead: Boolean = false,
)

/** Which field has the selection. It is remembered as a time, so it keeps its place when programs load or change. */
@Stable
class GuideCursor {
	var row by mutableIntStateOf(0)
		internal set

	/** Up and down go to what runs at this minute of the window, however long the programs between are. */
	var minute by mutableIntStateOf(0)
		internal set

	/** On the channel itself, left of its programs. */
	var onChannel by mutableStateOf(false)
		internal set

	/** Counts the moves to the left or right: only those bring the start of a program into view. */
	var sideways by mutableIntStateOf(0)
		internal set
}

/** What is selected: a program, or without one a time nothing is known about. */
@Immutable
data class GuideSelection(val channel: BaseItemDto, val program: BaseItemDto?, val start: LocalDateTime, val end: LocalDateTime)

enum class GuideMove { UP, DOWN, LEFT, RIGHT, PAGE_UP, PAGE_DOWN }

/** The user went beyond the shown time: load the next hours, or the ones before? */
enum class GuideQuestion { NEXT, PREVIOUS }

sealed interface GuideEvent {
	data class Message(@StringRes val text: Int) : GuideEvent

	/** The recording was changed: the window of the program is done. */
	data object Done : GuideEvent
}

/**
 * The guide: all channels with what runs on them for some hours. Programs come in batches of channels, first those of the
 * visible rows. With a filter all are loaded, and only channels with a match stay. An answer for a time that is no longer
 * shown is dropped. Knows no screen.
 */
@Suppress("TooManyFunctions")
class LiveTvGuideViewModel(
	private val repository: LiveTvRepository,
	private val server: DetailServer,
	private val refresh: DataRefreshService,
	private val options: () -> GuideOptions,
	private val now: () -> LocalDateTime = LocalDateTime::now,
	private val compute: CoroutineContext = Dispatchers.Default,
) : ViewModel() {
	private val _state = MutableStateFlow(options().let { GuideState(GuideWindow(now().truncatedTo(ChronoUnit.MINUTES), it.hours), it) })
	val state: StateFlow<GuideState> = _state.asStateFlow()

	val cursor = GuideCursor()

	private val selection = MutableStateFlow<GuideSelection?>(null)

	private val _details = MutableStateFlow<GuideSelection?>(null)

	/** What the header tells about; follows the selection with a delay, first with what the guide knows. */
	val details: StateFlow<GuideSelection?> = _details.asStateFlow()

	private val _question = MutableStateFlow<GuideQuestion?>(null)
	val question: StateFlow<GuideQuestion?> = _question.asStateFlow()

	private val _events = Channel<GuideEvent>(Channel.UNLIMITED)
	val events = _events.receiveAsFlow()

	private val visible = MutableStateFlow(IntRange.EMPTY)

	/** Asks for the programs again that are already there. */
	private val again = Channel<Unit>(Channel.CONFLATED)

	private var loadJob: Job? = null

	/** Some programs did not come: the next return tries again. */
	private var incomplete = false

	/** The selection was moved since the guide loads: it stays where it is. */
	private var moved = false

	/** A recording or favorite is being changed: a second press is dropped. */
	private var changing = false

	init {
		viewModelScope.launch {
			selection.collectLatest { selected ->
				delay(DETAIL_DELAY_MS)
				_details.value = selected
				val program = selected?.program ?: return@collectLatest
				val full = attempt("a program") { server.item(program.id) } ?: return@collectLatest
				_details.value = selected.copy(program = full)
			}
		}
	}

	/** The guide is on the screen (again). */
	fun onResumed() {
		val state = _state.value
		val time = now()
		val old = state.window.start.plusMinutes(MAX_AGE_MINUTES).isBefore(time)
		if (loadJob?.isActive == true && state.status == GuideStatus.LOADING && !old) return
		val current = state.status == GuideStatus.READY && !old && !incomplete && !repository.outdated && !state.window.start.isAfter(time)
		if (!current) load(time, focus = repository.lastChannel, channels = true)
	}

	/** The user closed the options or the filters. */
	fun onOptionsClosed() {
		val state = _state.value
		val changed = options()
		if (changed != state.options) load(maxOf(state.window.start, now()), channels = changed.sorting != state.options.sorting)
	}

	/** Shows the guide from [days] days after now. */
	fun pickDay(days: Int) = load(now().plusDays(days.toLong()))

	fun reset() = load(now())

	fun answer(yes: Boolean) {
		val question = _question.value ?: return
		_question.value = null
		val window = _state.value.window
		when {
			yes && question == GuideQuestion.NEXT -> load(window.end)
			yes -> load(window.start.minusHours(window.hours.toLong()), atEnd = true)
			// The channel is still behind the first program
			question == GuideQuestion.PREVIOUS -> {
				cursor.onChannel = true
				updateSelection()
			}
		}
	}

	private fun load(from: LocalDateTime, focus: UUID? = selectedRow()?.channel?.id, atEnd: Boolean = false, channels: Boolean = false) {
		loadJob?.cancel()
		again.tryReceive()
		incomplete = false
		moved = false
		val time = now()
		val options = options()
		val window = GuideWindow(maxOf(from, time).truncatedTo(ChronoUnit.MINUTES), options.hours)
		cursor.onChannel = false
		cursor.minute = if (atEnd) window.minutes - 1 else 0
		cursor.sideways++
		// The channels stay while other programs load; with a filter only the programs tell which ones there are
		val rows = if (options.filters.any()) emptyList() else _state.value.rows.map { it.copy(cells = null) }
		_state.value = GuideState(window, options, rows, _state.value.channels, GuideStatus.LOADING, window.start.isAfter(time))
		selection.value = null
		loadJob = viewModelScope.launch {
			val answered = if (channels || repository.channels.value.isEmpty()) repository.loadChannels() else true
			val all = repository.channels.value
			_state.value = _state.value.copy(channels = all.size)
			when {
				all.isEmpty() -> _state.value =
					_state.value.copy(rows = emptyList(), status = if (answered) GuideStatus.EMPTY else GuideStatus.UNREACHABLE)
				options.filters.any() -> loadFiltered(all, focus)
				else -> loadVisible(all, focus)
			}
		}
	}

	private suspend fun loadVisible(all: List<BaseItemDto>, focus: UUID?) {
		if (!moved) cursor.row = all.indexOfFirst { it.id == focus }.coerceAtLeast(0)
		cursor.row = cursor.row.coerceAtMost(all.lastIndex)
		visible.value = cursor.row..cursor.row
		_state.value = _state.value.copy(rows = all.map { GuideRow(it, null) }, status = GuideStatus.READY)
		updateSelection()

		val requested = sortedSetOf<Int>()
		coroutineScope {
			launch {
				for (request in again) requested.toList().forEach { launch { loadBatch(all, it) } }
			}
			visible.collect { rows ->
				val first = (rows.first - ROWS_AHEAD).coerceAtLeast(0) / PROGRAM_CHANNEL_BATCH
				val last = (rows.last + ROWS_AHEAD).coerceAtMost(all.lastIndex) / PROGRAM_CHANNEL_BATCH
				// The one with the selection first
				(first..last).sortedByDescending { it == cursor.row / PROGRAM_CHANNEL_BATCH }.forEach { batch ->
					if (requested.add(batch)) launch { loadBatch(all, batch) }
				}
			}
		}
	}

	private suspend fun loadBatch(all: List<BaseItemDto>, batch: Int) {
		val from = batch * PROGRAM_CHANNEL_BATCH
		val cells = cellsOf(all.subList(from, minOf(from + PROGRAM_CHANNEL_BATCH, all.size)))
		_state.value = _state.value.copy(
			rows = _state.value.rows.mapIndexed { index, row -> cells.getOrNull(index - from)?.let { row.copy(cells = it) } ?: row },
		)
		updateSelection()
	}

	private suspend fun loadFiltered(all: List<BaseItemDto>, focus: UUID?) {
		while (true) {
			// The first time the rows appear as they come, later the old ones stay until all are there
			val first = _state.value.status == GuideStatus.LOADING
			val rows = mutableListOf<GuideRow>()
			for (channels in all.chunked(PROGRAM_CHANNEL_BATCH)) {
				val cells = cellsOf(channels)
				channels.zip(cells).filter { (_, cells) -> cells.any(::matches) }.mapTo(rows) { (channel, cells) ->
					GuideRow(repository.channel(channel.id) ?: channel, cells)
				}
				if (first) showFiltered(rows.toList(), GuideStatus.LOADING, focus.takeUnless { moved })
			}
			val selected = selectedRow()?.channel?.id
			showFiltered(rows, if (rows.isEmpty()) GuideStatus.EMPTY else GuideStatus.READY, selected)
			again.receive()
		}
	}

	private fun matches(cell: GuideCell) = cell.program?.let(_state.value.options.filters::passesFilter) == true

	private fun showFiltered(rows: List<GuideRow>, status: GuideStatus, focus: UUID?) {
		val index = rows.indexOfFirst { it.channel.id == focus }
		cursor.row = if (index != -1) index else cursor.row.coerceIn(0, rows.lastIndex.coerceAtLeast(0))
		_state.value = _state.value.copy(rows = rows, status = status)
		updateSelection()
	}

	/** The cells of [channels], without programs when the server does not answer. */
	private suspend fun cellsOf(channels: List<BaseItemDto>): List<List<GuideCell>> {
		val (window, options) = _state.value
		val programs = repository.loadPrograms(channels.map { it.id }, window.start, window.end)
		if (programs == null) incomplete = true
		return withContext(compute) { channels.map { guideCells(programs?.get(it.id).orEmpty(), window, options) } }
	}

	/** Rows [first] to [last] are on the screen. */
	fun onVisible(first: Int, last: Int) {
		visible.value = first..last
	}

	private fun selectedRow() = _state.value.rows.getOrNull(cursor.row)

	/** False when the move leads out of the guide, to the buttons above. [held]: the key is being held down. */
	fun move(move: GuideMove, held: Boolean = false, page: Int = 1): Boolean {
		val last = _state.value.rows.lastIndex
		when (move) {
			GuideMove.UP -> if (cursor.row <= 0) return held else cursor.row--
			GuideMove.DOWN -> if (cursor.row < last) cursor.row++
			GuideMove.PAGE_UP -> cursor.row = (cursor.row - page).coerceAtLeast(0)
			GuideMove.PAGE_DOWN -> cursor.row = (cursor.row + page).coerceIn(0, last.coerceAtLeast(0))
			GuideMove.LEFT -> left(held)
			GuideMove.RIGHT -> right(held)
		}
		moved = true
		updateSelection()
		return true
	}

	private fun left(held: Boolean) {
		val row = selectedRow() ?: return
		val index = row.indexAt(cursor.minute)
		when {
			cursor.onChannel -> Unit
			index > 0 -> goTo(requireNotNull(row.cells)[index - 1])
			_state.value.ahead && row.cells != null -> if (!held) _question.value = GuideQuestion.PREVIOUS
			else -> cursor.onChannel = true
		}
	}

	private fun right(held: Boolean) {
		val row = selectedRow() ?: return
		val cells = row.cells
		val index = row.indexAt(cursor.minute)
		when {
			cursor.onChannel -> cursor.onChannel = false
			cells == null -> Unit
			index < cells.lastIndex -> goTo(cells[index + 1])
			!held -> _question.value = GuideQuestion.NEXT
		}
	}

	private fun goTo(cell: GuideCell) {
		cursor.minute = cell.start
		cursor.sideways++
	}

	/** Selects what lies at [minute] of [row], or the channel itself without one. */
	fun select(row: Int, minute: Int?) {
		if (row !in _state.value.rows.indices) return
		cursor.row = row
		cursor.onChannel = minute == null
		if (minute != null) cursor.minute = minute
		moved = true
		updateSelection()
	}

	/** On a channel this is what runs there now, null while the programs load. */
	fun selected(): GuideSelection? {
		val state = _state.value
		val row = selectedRow() ?: return null
		val cells = row.cells ?: return null
		val cell = if (cursor.onChannel) cells.firstOrNull() else cells.getOrNull(row.indexAt(cursor.minute))
		return cell?.let {
			GuideSelection(
				channel = row.channel,
				program = it.program,
				start = it.program?.startDate ?: state.window.timeAt(it.start),
				end = it.program?.endDate ?: state.window.timeAt(it.end),
			)
		}
	}

	private fun updateSelection() {
		selection.value = selected()
	}

	/** Whether [selection] runs already, so choosing it shows the channel and not the window of the program. */
	fun isRunning(selection: GuideSelection) = !selection.start.isAfter(now())

	// Favorites

	fun toggleFavorite(channel: UUID) = change {
		val favorite = repository.channel(channel)?.userData?.isFavorite == true
		val userData = attempt("a favorite") { server.setFavorite(channel, !favorite) }
		if (userData == null) {
			_events.trySend(GuideEvent.Message(R.string.favorite_change_failed))
			return@change
		}
		repository.patch(channel, userData)
		if (_state.value.options.sorting.favoritesFirst) repository.invalidate()
		refresh.lastFavoriteUpdate = Instant.now()
		_state.value = _state.value.copy(
			rows = _state.value.rows.map { if (it.channel.id == channel) it.copy(channel = it.channel.copy(userData = userData)) else it },
		)
		_details.value = _details.value?.let { if (it.channel.id == channel) it.copy(channel = it.channel.copy(userData = userData)) else it }
		updateSelection()
	}

	// Recordings

	fun record(program: UUID) = changeRecording(program, cancel = false, series = false) { server.record(program) }
	fun recordSeries(program: UUID) = changeRecording(program, cancel = false, series = true) { server.recordSeries(program) }
	fun cancelRecording(program: UUID, timer: String) = changeRecording(program, cancel = true, series = false) { server.cancelTimer(timer) }
	fun cancelSeries(program: UUID, timer: String) = changeRecording(program, cancel = true, series = true) { server.cancelSeriesTimer(timer) }

	private fun changeRecording(program: UUID, cancel: Boolean, series: Boolean, request: suspend () -> Unit) = change {
		if (attempt("a recording") { request() } == null) {
			_events.trySend(GuideEvent.Message(R.string.recording_change_failed))
			return@change
		}
		if (cancel) refresh.lastDeletedItemId = program
		_events.trySend(GuideEvent.Message(if (cancel) R.string.msg_recording_cancelled else R.string.msg_set_to_record))
		_events.trySend(GuideEvent.Done)
		// Which timers there are now only the server knows
		repeat(PROGRAM_ATTEMPTS) { attempt ->
			if (attempt > 0) delay(PROGRAM_RETRY_MS)
			val changed = attempt("a program") { server.program(program) } ?: return@repeat
			showProgram(changed)
			if (series) reloadPrograms()
			return@change
		}
	}

	/** The timers of [program] as the server has them now. */
	private fun showProgram(program: BaseItemDto) {
		fun BaseItemDto.updated() = if (id == program.id) copy(timerId = program.timerId, seriesTimerId = program.seriesTimerId) else this
		_state.value = _state.value.copy(
			rows = _state.value.rows.map { row ->
				if (row.cells?.any { it.program?.id == program.id } != true) row
				else row.copy(cells = row.cells.map { it.copy(program = it.program?.updated()) })
			},
		)
		_details.value = _details.value?.let { it.copy(program = it.program?.updated()) }
		updateSelection()
	}

	/** Other broadcasts of the series are planned now, or no longer. */
	private fun reloadPrograms() {
		viewModelScope.launch {
			delay(SCHEDULE_DELAY_MS)
			again.trySend(Unit)
		}
	}

	/** The options of the series recording as the server has them, null (with a message) when it does not say. */
	suspend fun seriesTimer(id: String): SeriesTimerInfoDto? {
		val timer = attempt("a series recording") { server.seriesTimer(id) }
		if (timer == null) _events.trySend(GuideEvent.Message(R.string.recording_change_failed))
		return timer
	}

	fun saveSeriesTimer(timer: SeriesTimerInfoDto) = change {
		if (attempt("a series recording") { server.saveSeriesTimer(timer) } == null) {
			_events.trySend(GuideEvent.Message(R.string.recording_change_failed))
			return@change
		}
		_events.trySend(GuideEvent.Message(R.string.msg_settings_updated))
		_events.trySend(GuideEvent.Done)
		reloadPrograms()
	}

	private fun change(action: suspend () -> Unit) {
		if (changing) return
		changing = true
		viewModelScope.launch {
			try {
				action()
			} finally {
				changing = false
			}
		}
	}

	private suspend fun <T : Any> attempt(name: String, request: suspend () -> T?): T? = try {
		request()
	} catch (error: CancellationException) {
		throw error
	} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
		Timber.w(error, "Unable to load or change %s of the guide", name)
		null
	}
}
