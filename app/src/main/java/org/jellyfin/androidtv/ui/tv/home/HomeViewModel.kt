package org.jellyfin.androidtv.ui.tv.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.constant.ChangeTriggerType
import org.jellyfin.androidtv.data.model.AppNotification
import org.jellyfin.androidtv.data.repository.ItemListStore
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.tv.library.LibraryItemLoader
import org.jellyfin.androidtv.ui.tv.music.QueueTrackKeys
import org.jellyfin.androidtv.ui.tv.rows.ItemRow
import org.jellyfin.androidtv.ui.tv.rows.ROW_RETRY_DELAYS_MS
import org.jellyfin.androidtv.ui.tv.rows.ROW_RETURN_DELAY_MS
import org.jellyfin.androidtv.ui.tv.rows.RowEntry
import org.jellyfin.androidtv.ui.tv.rows.RowRefreshSignals
import org.jellyfin.androidtv.ui.tv.rows.RowSelector
import org.jellyfin.androidtv.ui.tv.rows.RowsStatus
import org.jellyfin.androidtv.ui.tv.rows.TvColumnRow
import org.jellyfin.androidtv.ui.tv.rows.buildRowEntries
import org.jellyfin.androidtv.ui.tv.rows.findEntry
import org.jellyfin.androidtv.ui.tv.rows.isDeleted
import org.jellyfin.androidtv.util.apiclient.isFinalAnswer
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.model.api.BaseItemDto
import timber.log.Timber
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.IdentityHashMap
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException

/** Makes cards and texts of the home rows; needs the Android context, so tests bring their own. */
interface HomeRowFactory {
	fun title(def: HomeRowDef): String

	/** Off the main thread. */
	fun entry(def: HomeRowDef, item: BaseItemDto, key: String): RowEntry

	/** The Live TV buttons; [manage] adds the ones for users who may manage recordings. Off the main thread. */
	fun buttons(def: HomeRowDef, manage: Boolean): List<RowEntry>

	val nowPlayingTitle: String

	/** A track of the music queue. Off the main thread. */
	fun track(track: BaseRowItem, key: String): RowEntry
}

/** The server announces changes in bursts (library scan, progress reports): reload once when the burst is over. */
const val HOME_SERVER_CHANGE_DEBOUNCE_MS = 2_000L

/** The first rows wait this long for the libraries, so the "Latest" rows are there from the start when they are known. */
private const val LIBRARIES_WAIT_MS = 500L

/** Without the libraries for this long the server counts as not answering. */
const val LIBRARIES_LATE_MS = 5_000L

/** How often the screen looks whether a program that is on now has ended. */
const val ON_NOW_CHECK_MS = 60_000L

/**
 * The rows of the home screen: which there are ([settings], libraries), what they show and when they load again. Every
 * row shows its last known items at once ([store]) and then the server's answer; a row without items is not shown. A
 * failed request never empties a row, it is repeated while the screen is visible.
 *
 * All state is touched on the main thread only; cards are built in [workContext].
 */
@Suppress("LongParameterList", "TooManyFunctions")
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class HomeViewModel(
	/** The current settings; waits until a user is signed in. */
	private val settings: suspend () -> HomeRowSettings,
	private val userViews: UserViewsRepository,
	private val loader: HomeRowLoader,
	private val store: ItemListStore,
	private val signals: RowRefreshSignals,
	private val itemLoader: LibraryItemLoader,
	/** Messages of the server that something changed; only listened to while the screen is visible. */
	private val serverChanges: Flow<Unit> = emptyFlow(),
	/** Emits a new value when settings of the account came late. */
	private val settingsArrived: Flow<Any?> = emptyFlow(),
	/** The music queue from the current track on, empty while nothing plays. */
	nowPlaying: Flow<List<BaseRowItem>> = flowOf(emptyList()),
	notifications: Flow<List<AppNotification>> = flowOf(emptyList()),
	/** Called with the libraries whenever they changed (loads their display preferences ahead). */
	private val onLibraries: (Collection<BaseItemDto>) -> Unit = {},
	private val workContext: CoroutineContext = Dispatchers.Default,
	private val now: () -> Instant = Instant::now,
) : ViewModel() {
	private class Row(val def: HomeRowDef) {
		/** Null until something is known, from the store or the server. */
		var items: List<BaseItemDto>? = null
		var entries: List<RowEntry> = emptyList()

		/** The factory that made [entries]: another one makes all cards anew. */
		var builtWith: HomeRowFactory? = null

		/** The row as it was published last; the same object while nothing changed. */
		var shown: ItemRow? = null
		var answered = false
		var failed = false
		var requestedAt: Instant? = null
		var job: Job? = null

		/** Counts the builds of the cards: only the last one started is shown. */
		var build = 0
	}

	private val factory = MutableStateFlow<HomeRowFactory?>(null)
	private var rows: List<Row> = emptyList()
	private var libraries: Collection<BaseItemDto>? = null
	private var current: HomeRowSettings? = null
	private var started = false

	/** The libraries should be here by now. */
	private var librariesLate = false
	private val updateLock = Mutex()
	private var settingsJob: Job? = null
	private var returnJob: Job? = null

	private val nowPlayingRow: Flow<ItemRow?> = flow {
		var row: ItemRow? = null
		var builtWith: HomeRowFactory? = null
		val trackKeys = QueueTrackKeys()
		emitAll(combine(nowPlaying, factory) { tracks, factory -> tracks to factory }.mapLatest { (tracks, factory) ->
			val previous = row?.entries.orEmpty().takeIf { builtWith === factory }.orEmpty()
			val keys = tracks.associateWithTo(IdentityHashMap(), trackKeys::of)
			row = if (factory == null || tracks.isEmpty()) null else ItemRow(
				key = NOW_PLAYING_KEY,
				title = factory.nowPlayingTitle,
				entries = withContext(workContext) {
					buildRowEntries(
						items = tracks,
						previous = previous,
						id = keys::getValue,
						unchanged = { _, _ -> false },
						create = factory::track,
					)
				},
			)
			builtWith = factory
			row
		})
	}

	private val visible = MutableStateFlow(false)
	private val sections = MutableStateFlow<List<ItemRow>>(emptyList())
	private val _status = MutableStateFlow(RowsStatus.LOADING)
	val status: StateFlow<RowsStatus> = _status.asStateFlow()

	/** All rows of the screen: "Now playing" and notifications on top while there are any, then the sections. */
	val column: StateFlow<List<TvColumnRow>> = HomeNotifications.columnRows(sections, notifications, nowPlayingRow)
		.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

	val selector = RowSelector(viewModelScope, column)

	/** Starts the screen with [factory], or builds all cards again with it (other screen density, light mode). */
	fun setFactory(factory: HomeRowFactory) {
		this.factory.value = factory
		if (started) {
			rows.forEach { row -> row.items?.let { show(row, it) } ?: showButtons(row) }
			return
		}
		started = true

		viewModelScope.launch {
			// The libraries of the last start are there at once
			libraries = withTimeoutOrNull(LIBRARIES_WAIT_MS) { userViews.views.first() }?.also(onLibraries)
			refreshSettings()
			if (libraries == null) launch {
				delay(LIBRARIES_LATE_MS)
				librariesLate = true
				publish()
			}
			// Not asked for behind another screen or in the background
			visible.flatMapLatest { if (it) userViews.views else emptyFlow() }.collect { views ->
				if (views == libraries) return@collect
				libraries = views
				onLibraries(views)
				if (current != null) update()
			}
		}

		viewModelScope.launch {
			visible.flatMapLatest { if (it) serverChanges else emptyFlow() }
				.debounce(HOME_SERVER_CHANGE_DEBOUNCE_MS)
				.collect { if (visible.value) reload() }
		}

		viewModelScope.launch { settingsArrived.drop(1).collect { refreshSettings() } }
		viewModelScope.launch { store.prune() }
	}

	/** Reads the settings again: sections, tiles, series thumbnails, days of "Next up". Rows that stay keep their cards. */
	fun refreshSettings() {
		settingsJob?.cancel()
		settingsJob = viewModelScope.launch {
			val settings = settings()
			// On its own: another change must not cut an update short, its rows would never load
			if (settings != current) viewModelScope.launch { update(settings) }
		}
	}

	private suspend fun update(changed: HomeRowSettings? = null) = updateLock.withLock {
		val settings = changed ?: current ?: return@withLock
		current = settings
		val before = rows.associateBy { it.def.key }
		val defs = HomeRowDefs.of(settings, libraries)
		val next = defs.map { def -> before[def.key]?.takeIf { it.def == def } ?: Row(def) }
		rows.filter { it !in next }.forEach { it.job?.cancel() }
		rows = next

		// The last known items of all new rows first, shown together, then the server
		val new = next.filter { before[it.def.key] !== it }
		coroutineScope {
			// All at the same time: the main thread is busy while the screen opens, each turn over it would cost a while
			new.forEach { row -> launch { showStored(row, before[row.def.key]) } }
		}
		publish()
		new.forEach(::load)
		// The tiles show the libraries, new ones too
		libraries?.let { views -> rows.filter { it.def.query == HomeRowQuery.Views }.forEach { row -> answer(row, views.toList()) } }
	}

	private suspend fun showStored(row: Row, before: Row?) {
		// A row that only changed (other days for "Next up") keeps its cards until the answer is there
		val items = row.def.query.cacheName?.let(store::key)?.let { store.read(it) } ?: before?.items ?: return
		row.items = items
		val factory = factory.value
		row.entries = build(row, items)
		row.builtWith = factory
	}

	private fun load(row: Row) {
		when (row.def.query) {
			HomeRowQuery.Views -> return
			is HomeRowQuery.LiveTvButtons -> return showButtons(row)
			else -> Unit
		}

		row.job?.cancel()
		row.job = viewModelScope.launch {
			// Taken before the request: its answer belongs to the user signed in now
			val storeKey = row.def.query.cacheName?.let(store::key)
			var failures = 0
			while (true) {
				row.requestedAt = now()
				val items = request(row.def)
				if (items != null) {
					answer(row, items)
					storeKey?.let { store.write(it, items) }
					return@launch
				}
				row.failed = true
				publish()
				delay(ROW_RETRY_DELAYS_MS[failures.coerceAtMost(ROW_RETRY_DELAYS_MS.lastIndex)])
				failures++
				visible.first { it }
			}
		}
	}

	private suspend fun request(def: HomeRowDef): List<BaseItemDto>? = try {
		loader.load(def.query)
	} catch (error: CancellationException) {
		throw error
	} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
		Timber.w(error, "Unable to load the home row %s", def.key)
		if (error.isFinalAnswer) emptyList() else null
	}

	private fun answer(row: Row, items: List<BaseItemDto>) {
		row.answered = true
		row.failed = false
		show(row, items)
	}

	private fun show(row: Row, items: List<BaseItemDto>) {
		row.items = items
		val build = ++row.build
		viewModelScope.launch {
			val factory = factory.value
			val entries = build(row, items)
			if (row.build != build) return@launch
			row.entries = entries
			row.builtWith = factory
			publish()
		}
	}

	private suspend fun build(row: Row, items: List<BaseItemDto>): List<RowEntry> {
		val factory = factory.value ?: return emptyList()
		val previous = if (row.builtWith === factory) row.entries else emptyList()
		return withContext(workContext) {
			buildRowEntries(
				items = items,
				previous = previous,
				id = { it.id.toString() },
				unchanged = { entry, item -> entry.row.baseItem == item },
				create = { item, key -> factory.entry(row.def, item, key) },
			)
		}
	}

	private fun showButtons(row: Row) {
		val query = row.def.query as? HomeRowQuery.LiveTvButtons ?: return
		val factory = factory.value ?: return
		val build = ++row.build
		viewModelScope.launch {
			val entries = withContext(workContext) { factory.buttons(row.def, query.manage) }
			if (row.build != build) return@launch
			row.answered = true
			row.entries = entries
			publish()
		}
	}

	private fun publish() {
		// Without a program on air (no tuner) the Live TV buttons lead nowhere
		val onAir = rows.any { it.def.query == HomeRowQuery.OnNow && it.entries.isNotEmpty() }
		val shown = rows
			.filter { it.entries.isNotEmpty() && (onAir || it.def.query !is HomeRowQuery.LiveTvButtons) }
			.map { row ->
				row.shown?.takeIf { it.entries === row.entries } ?: ItemRow(
					key = row.def.key,
					title = factory.value?.title(row.def),
					entries = row.entries,
					queryType = row.def.queryType,
					backdropKey = row.def.backdropKey,
				).also { row.shown = it }
			}
		sections.value = shown

		val waiting = rows.filter { !it.answered && it.def.query !is HomeRowQuery.LiveTvButtons && it.def.query != HomeRowQuery.Views }
		_status.value = when {
			shown.isNotEmpty() -> RowsStatus.READY
			current == null -> RowsStatus.LOADING
			waiting.any { !it.failed } -> RowsStatus.LOADING
			waiting.isNotEmpty() -> RowsStatus.UNREACHABLE
			libraries == null -> if (librariesLate) RowsStatus.UNREACHABLE else RowsStatus.LOADING
			// Answered with items whose cards are still being built
			rows.any { it.entries.isEmpty() && !it.items.isNullOrEmpty() } -> RowsStatus.LOADING
			else -> RowsStatus.EMPTY
		}
	}

	/** Loads every row anew, also the libraries (Home pressed on the home screen). */
	fun reload() {
		userViews.refresh()
		reloadRows()
	}

	private fun reloadRows() = rows.forEach(::load)

	/** The screen is shown (again): shows deletions, refreshes the focused card and the rows whose content changed. */
	fun onResumed() {
		val first = !visible.value && returnJob == null
		visible.value = true
		removeDeleted()
		returnJob?.cancel()
		returnJob = viewModelScope.launch {
			if (!first) {
				refreshSettings()
				focusedItem()?.let { refreshItem(it) }
				delay(ROW_RETURN_DELAY_MS)
				signals.awaitPlaybackReported()
				rows.filter(::isOutdated).forEach(::load)
			}
			// Programs end while the screen stays open
			while (true) {
				delay(ON_NOW_CHECK_MS)
				visible.first { it }
				rows.filter { it.def.query == HomeRowQuery.OnNow && it.job?.isActive != true && isOutdated(it) }.forEach(::load)
			}
		}
	}

	fun onPaused() {
		visible.value = false
	}

	private fun focusedItem(): UUID? {
		val focus = selector.focus ?: return null
		val key = focus.key ?: return null
		return sections.value.findEntry(focus.rowKey, key)?.row?.itemId
	}

	private fun isOutdated(row: Row): Boolean {
		val requestedAt = row.requestedAt ?: return false
		if (row.def.query == HomeRowQuery.OnNow && row.hasEnded()) return true
		if (row.def.triggers.isEmpty()) return false
		return (row.def.triggers + ChangeTriggerType.UserDataUpdate).any { trigger -> signals.last(trigger)?.isAfter(requestedAt) == true }
	}

	/** A program of the row is over. The SDK tells its times in the local time of the device. */
	private fun Row.hasEnded(): Boolean {
		val time = LocalDateTime.ofInstant(now(), ZoneId.systemDefault())
		return items.orEmpty().any { it.endDate?.isAfter(time) == false }
	}

	private fun removeDeleted() {
		val id = signals.deletedItemId() ?: return
		if (rows.none { row -> row.items.orEmpty().any { it.isDeleted(id) } }) return
		rows.forEach { row ->
			val items = row.items ?: return@forEach
			if (items.any { it.isDeleted(id) }) show(row, items.filterNot { it.isDeleted(id) })
		}
		signals.deletionHandled()
	}

	private fun removeItem(id: UUID) = rows.forEach { row ->
		val items = row.items ?: return@forEach
		if (items.any { it.id == id }) show(row, items.filterNot { it.id == id })
	}

	/** Played or favorite changed in the menu: the changed item in every row, not the focused one. */
	fun onItemChanged(id: UUID) {
		viewModelScope.launch { refreshItem(id) }
		rows.filter { row ->
			val query = row.def.query
			(query == HomeRowQuery.Watchlist || query == HomeRowQuery.Favorites || query is HomeRowQuery.Resume) && isOutdated(row)
		}.forEach(::load)
	}

	private suspend fun refreshItem(id: UUID) {
		if (rows.none { row -> row.items.orEmpty().any { it.id == id } }) return
		val item = try {
			itemLoader.load(id)
		} catch (error: CancellationException) {
			throw error
		} catch (error: InvalidStatusException) {
			if (error.status == NOT_FOUND) removeItem(id) else Timber.w(error, "Unable to refresh an item")
			return
		} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
			Timber.w(error, "Unable to refresh an item")
			return
		}
		rows.forEach { row ->
			val items = row.items ?: return@forEach
			if (items.any { it.id == id }) show(row, items.map { if (it.id == id) item else it })
		}
	}

	companion object {
		const val NOW_PLAYING_KEY = "nowplaying"
		private const val NOT_FOUND = 404
	}
}
