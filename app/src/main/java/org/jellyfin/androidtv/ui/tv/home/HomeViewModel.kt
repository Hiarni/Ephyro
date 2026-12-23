package org.jellyfin.androidtv.ui.tv.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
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
import org.jellyfin.androidtv.data.model.AppNotification
import org.jellyfin.androidtv.data.repository.ItemListStore
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.tv.library.LibraryItemLoader
import org.jellyfin.androidtv.ui.tv.rows.ItemRow
import org.jellyfin.androidtv.ui.tv.rows.RowEntry
import org.jellyfin.androidtv.ui.tv.rows.TvColumnRow
import org.jellyfin.androidtv.ui.tv.rows.buildRowEntries
import org.jellyfin.androidtv.ui.tv.rows.findEntry
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.model.api.BaseItemDto
import timber.log.Timber
import java.time.Instant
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

enum class HomeStatus {
	/** Rows are still on their way. */
	LOADING,

	/** At least one row is shown. */
	READY,

	/** Every row answered and has nothing to show. */
	EMPTY,

	/** Nothing to show because the server does not answer; it is asked again in the background. */
	UNREACHABLE,
}

/** What the header and the backdrop show: the card the focus rests on. */
class HomeSelection(val entry: RowEntry?, val backdropKey: String?) {
	override fun equals(other: Any?) = other is HomeSelection && other.entry === entry && other.backdropKey == backdropKey
	override fun hashCode() = System.identityHashCode(entry) * 31 + backdropKey.hashCode()

	companion object {
		val None = HomeSelection(null, null)
	}
}

/** How long a row waits before it asks again after a failure; the last one repeats. */
val HOME_RETRY_DELAYS_MS = listOf(2_000L, 5_000L, 10_000L, 30_000L)

/** The header and the backdrop follow the focus once it rests this long, not every card a held key passes. */
const val HOME_SETTLE_MS = 120L

/** Rows reload this long after coming back, so the way in stays smooth. */
const val HOME_RETURN_DELAY_MS = 1_500L

/** The server announces changes in bursts (library scan, progress reports): reload once when the burst is over. */
const val HOME_SERVER_CHANGE_DEBOUNCE_MS = 2_000L

/** The first rows wait this long for the libraries, so the "Latest" rows are there from the start when they are known. */
private const val LIBRARIES_WAIT_MS = 500L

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
	private val signals: HomeRefreshSignals,
	private val itemLoader: LibraryItemLoader,
	/** Messages of the server that something changed; only listened to while the screen is visible. */
	private val serverChanges: Flow<Unit> = emptyFlow(),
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
	private val updateLock = Mutex()
	private var settingsJob: Job? = null
	private var returnJob: Job? = null

	private val nowPlayingRow: Flow<ItemRow?> = flow {
		var row: ItemRow? = null
		var builtWith: HomeRowFactory? = null
		emitAll(combine(nowPlaying, factory) { tracks, factory -> tracks to factory }.mapLatest { (tracks, factory) ->
			val previous = row?.entries.orEmpty().takeIf { builtWith === factory }.orEmpty()
			row = if (factory == null || tracks.isEmpty()) null else ItemRow(
				key = NOW_PLAYING_KEY,
				title = factory.nowPlayingTitle,
				entries = withContext(workContext) {
					buildRowEntries(
						items = tracks,
						previous = previous,
						id = { it.itemId.toString() },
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
	private val _status = MutableStateFlow(HomeStatus.LOADING)
	val status: StateFlow<HomeStatus> = _status.asStateFlow()

	/** All rows of the screen: "Now playing" and notifications on top while there are any, then the sections. */
	val column: StateFlow<List<TvColumnRow>> = HomeNotifications.columnRows(sections, notifications, nowPlayingRow)
		.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

	private class Focus(val rowKey: String, val key: String?)

	private val focus = MutableStateFlow<Focus?>(null)

	/**
	 * The card with the focus as its row shows it now, so a refreshed item also refreshes the header; null until a card
	 * had the focus.
	 */
	val selection: StateFlow<HomeSelection?> = combine(focus, column) { focus, rows ->
		if (focus == null) return@combine null
		if (focus.key == null) return@combine HomeSelection.None
		HomeSelection(
			entry = rows.findEntry(focus.rowKey, focus.key),
			backdropKey = (rows.firstOrNull { it.key == focus.rowKey } as? ItemRow)?.backdropKey,
		)
	}
		.distinctUntilChanged()
		.debounce(HOME_SETTLE_MS)
		.stateIn(viewModelScope, SharingStarted.Eagerly, null)

	/** Starts the screen with [factory], or builds all cards again with it (other screen density, light mode). */
	fun setFactory(factory: HomeRowFactory) {
		this.factory.value = factory
		if (started) {
			rows.forEach { row -> row.items?.let { show(row, it, reuse = false) } ?: showButtons(row) }
			return
		}
		started = true

		viewModelScope.launch {
			// The libraries of the last start are there at once
			libraries = withTimeoutOrNull(LIBRARIES_WAIT_MS) { userViews.views.first() }?.also(onLibraries)
			refreshSettings()
			userViews.views.collect { views ->
				if (views == libraries) return@collect
				libraries = views
				onLibraries(views)
				if (current != null) update()
			}
		}

		viewModelScope.launch {
			visible.flatMapLatest { if (it) serverChanges else emptyFlow() }
				.debounce(HOME_SERVER_CHANGE_DEBOUNCE_MS)
				.collect { if (visible.value) reloadRows() }
		}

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
		for (row in new) {
			val items = row.def.query.cacheName?.let(store::key)?.let { store.read(it) } ?: continue
			row.items = items
			row.entries = build(row, items, reuse = true)
		}
		publish()
		new.forEach(::load)
		// The tiles show the libraries, new ones too
		libraries?.let { views -> rows.filter { it.def.query == HomeRowQuery.Views }.forEach { row -> answer(row, views.toList()) } }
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
				delay(HOME_RETRY_DELAYS_MS[failures.coerceAtMost(HOME_RETRY_DELAYS_MS.lastIndex)])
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
		null
	}

	private fun answer(row: Row, items: List<BaseItemDto>) {
		row.answered = true
		row.failed = false
		show(row, items)
	}

	private fun show(row: Row, items: List<BaseItemDto>, reuse: Boolean = true) {
		row.items = items
		val build = ++row.build
		viewModelScope.launch {
			val entries = build(row, items, reuse)
			if (row.build != build) return@launch
			row.entries = entries
			publish()
		}
	}

	private suspend fun build(row: Row, items: List<BaseItemDto>, reuse: Boolean): List<RowEntry> {
		val factory = factory.value ?: return emptyList()
		val previous = if (reuse) row.entries else emptyList()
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
			shown.isNotEmpty() -> HomeStatus.READY
			current == null -> HomeStatus.LOADING
			waiting.any { !it.failed } -> HomeStatus.LOADING
			waiting.isNotEmpty() -> HomeStatus.UNREACHABLE
			libraries == null -> HomeStatus.LOADING
			// Answered with items whose cards are still being built
			rows.any { it.entries.isEmpty() && !it.items.isNullOrEmpty() } -> HomeStatus.LOADING
			else -> HomeStatus.EMPTY
		}
	}

	/** Loads every row anew, also the libraries (Home pressed on the home screen). */
	fun reload() {
		userViews.refresh()
		reloadRows()
	}

	private fun reloadRows() = rows.forEach(::load)

	/** A card got the focus; [key] null: something in the row [rowKey] that is no item (a notification). */
	fun onFocused(rowKey: String, key: String?) {
		focus.value = Focus(rowKey, key)
	}

	/** The screen is shown (again): shows deletions, refreshes the focused card and the rows whose content changed. */
	fun onResumed() {
		val first = !visible.value && returnJob == null
		visible.value = true
		removeDeleted()
		returnJob?.cancel()
		returnJob = viewModelScope.launch {
			if (first) return@launch
			refreshSettings()
			focusedItem()?.let { refreshItem(it) }
			delay(HOME_RETURN_DELAY_MS)
			rows.filter(::isOutdated).forEach(::load)
		}
	}

	fun onPaused() {
		visible.value = false
	}

	private fun focusedItem(): UUID? {
		val focus = focus.value ?: return null
		val key = focus.key ?: return null
		return sections.value.findEntry(focus.rowKey, key)?.row?.itemId
	}

	private fun isOutdated(row: Row): Boolean {
		val requestedAt = row.requestedAt ?: return false
		return row.def.triggers.any { trigger -> signals.last(trigger)?.isAfter(requestedAt) == true }
	}

	private fun removeDeleted() {
		val id = signals.deletedItemId() ?: return
		if (rows.none { row -> row.items.orEmpty().any { it.id == id } }) return
		removeItem(id)
		signals.deletionHandled()
	}

	private fun removeItem(id: UUID) = rows.forEach { row ->
		val items = row.items ?: return@forEach
		if (items.any { it.id == id }) show(row, items.filterNot { it.id == id })
	}

	/** Played or favorite changed in the menu: the changed item in every row, not the focused one. */
	fun onItemChanged(id: UUID) {
		viewModelScope.launch { refreshItem(id) }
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
