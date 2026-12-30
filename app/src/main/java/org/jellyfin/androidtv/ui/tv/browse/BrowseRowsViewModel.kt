package org.jellyfin.androidtv.ui.tv.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.constant.ChangeTriggerType
import org.jellyfin.androidtv.ui.itemhandling.BaseItemPersonBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ChapterItemInfoBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.GridButtonBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.SeriesTimerInfoDtoBaseRowItem
import org.jellyfin.androidtv.ui.tv.home.ON_NOW_CHECK_MS
import org.jellyfin.androidtv.ui.tv.library.LibraryItemLoader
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
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import timber.log.Timber
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException

/** Makes titles and cards of the rows of an overview. */
interface BrowseRowFactory {
	fun title(title: BrowseRowTitle): String

	/** Off the main thread. */
	fun entry(style: BrowseCardStyle, content: BrowseContent, key: String): RowEntry
}

/** Rows loaded ahead of the focused one; a library can have hundreds of genres. */
const val BROWSE_ROWS_AHEAD = 6

/** A row that takes longer to answer no longer holds back the rows below it. */
const val BROWSE_ROW_PATIENCE_MS = 700L

/** The next page loads once the focus is this part of a page away from the last loaded item (as in the leanback rows). */
private const val PAGE_AHEAD = 1 / 1.7

/**
 * The rows of an overview: which there are ([source]), what they show and when they load. Only rows near the focus are
 * asked for, and long rows page by page. A row without items is not shown. A failed request never empties a row, it is
 * repeated while the screen is visible.
 *
 * All state is touched on the main thread only; cards are built in [workContext].
 */
@Suppress("TooManyFunctions")
class BrowseRowsViewModel(
	private val source: BrowseRowsSource,
	private val loader: BrowseRowLoader,
	private val signals: RowRefreshSignals,
	private val itemLoader: LibraryItemLoader,
	private val workContext: CoroutineContext = Dispatchers.Default,
	private val now: () -> Instant = Instant::now,
) : ViewModel() {
	private class Row(val spec: BrowseRowSpec) {
		/** Without the buttons; null until the server answered. */
		var contents: List<BrowseContent>? = null
		var total = 0
		var entries: List<RowEntry> = emptyList()

		/** The factory that made [entries]: another one makes all cards anew. */
		var builtWith: BrowseRowFactory? = null

		/** The row as it was published last; the same object while nothing changed. */
		var shown: ItemRow? = null
		var failed = false

		/** Took too long to answer, see [BROWSE_ROW_PATIENCE_MS]. */
		var late = false
		var requestedAt: Instant? = null
		var job: Job? = null
		var pageJob: Job? = null

		/** Counts the builds of the cards: only the last one started is shown. */
		var build = 0

		/** The buttons and items to show; nothing when only buttons are left that do not stand alone. */
		fun cards(): List<BrowseContent> {
			val contents = contents ?: return emptyList()
			if (contents.isEmpty() && !spec.keepWithoutItems) return emptyList()
			return spec.buttons.map { BrowseContent.Button(it) } + contents
		}

		/** Answered and nothing to show. */
		val isEmpty get() = contents != null && cards().isEmpty()

		/** Its place is still open: rows below it would move when it arrives. */
		val isAwaited get() = entries.isEmpty() && !isEmpty && !failed && !late
	}

	private var factory: BrowseRowFactory? = null
	private var rows: List<Row>? = null
	private var sourceFailed = false
	private var sourceJob: Job? = null
	private var returnJob: Job? = null
	private val visible = MutableStateFlow(false)

	private val _column = MutableStateFlow<List<TvColumnRow>>(emptyList())
	val column: StateFlow<List<TvColumnRow>> = _column.asStateFlow()

	private val _status = MutableStateFlow(RowsStatus.LOADING)
	val status: StateFlow<RowsStatus> = _status.asStateFlow()

	/** The server has nothing for this screen, only its buttons are left. */
	private val _onlyButtons = MutableStateFlow(false)
	val onlyButtons: StateFlow<Boolean> = _onlyButtons.asStateFlow()

	/** No row is waited for anymore: what follows below the rows keeps its place. */
	private val _settled = MutableStateFlow(false)
	val settled: StateFlow<Boolean> = _settled.asStateFlow()

	val selector = RowSelector(viewModelScope, column)

	init {
		viewModelScope.launch { selector.focusChanges.collect { followFocus() } }
	}

	/** Starts the screen with [factory], or builds all cards again with it (other screen density, light mode). */
	fun setFactory(factory: BrowseRowFactory) {
		val first = this.factory == null
		this.factory = factory
		if (first) {
			source.initial?.let(::apply)
			loadRows()
		}
		// On the first call these are rows of [setRows] that were answered before
		rows?.forEach { row -> if (row.contents != null) show(row) }
	}

	/** The rows of a screen that finds out by itself which there are (details); unchanged ones stay as they are. */
	fun setRows(specs: List<BrowseRowSpec>) = apply(specs)

	/** Something changed on the screen itself: loads the rows again that depend on it. */
	fun reloadOutdated() = rows.orEmpty().filter { it.spec.query.known == null && isOutdated(it) }.forEach(::load)

	/** Loads the row [key] again, if it was asked for. */
	fun reload(key: String) = rows.orEmpty().filter { it.spec.key == key && it.requestedAt != null }.forEach(::load)

	/** Asks which rows there are; the known ones stay until then. */
	private fun loadRows() {
		val load = source.load ?: return
		sourceJob?.cancel()
		sourceJob = viewModelScope.launch {
			val specs = retrying(
				name = "rows",
				finally = { rows?.map { it.spec }.orEmpty() },
				onFailure = { sourceFailed = true },
			) { load() }
			sourceFailed = false
			apply(specs)
		}
	}

	private fun apply(specs: List<BrowseRowSpec>) {
		val before = rows.orEmpty().associateBy { it.spec.key }
		val next = specs.map { spec ->
			val old = before[spec.key]
			// A row that only changed keeps its cards until the answer is there
			if (old?.spec == spec) old.also { row ->
				// One that has not answered yet must not hold back the shown ones when it moved in front of them
				if (column.value.isNotEmpty()) row.late = true
			} else Row(spec).also { row ->
				row.contents = old?.contents
				row.entries = old?.entries.orEmpty()
				row.builtWith = old?.builtWith
				// It joins the rows that are shown already: they do not wait for it
				row.late = column.value.isNotEmpty()
			}
		}
		before.values.filter { it !in next }.forEach { row ->
			row.job?.cancel()
			row.pageJob?.cancel()
		}
		rows = next
		publish()
		followFocus()
	}

	/** Loads what the focus is heading for: the next rows, and the next page of its row. */
	private fun followFocus() {
		val rows = rows ?: return
		val focus = selector.focus
		val focused = rows.indexOfFirst { it.spec.key == focus?.rowKey }

		var ahead = 0
		for ((index, row) in rows.withIndex()) {
			if (ahead >= BROWSE_ROWS_AHEAD) break
			if (row.requestedAt == null) load(row)
			if (index > focused && !row.isEmpty) ahead++
		}

		val row = rows.getOrNull(focused) ?: return
		val index = row.entries.indexOfFirst { it.model.key == focus?.key }
		if (index >= 0) loadPage(row, index - row.spec.buttons.size)
	}

	private fun load(row: Row) {
		row.job?.cancel()
		row.pageJob?.cancel()
		row.requestedAt = now()
		// Only the first answer is waited for: an empty row that fills later must not take the others off the screen
		if (row.contents != null) row.late = true
		row.job = viewModelScope.launch {
			val patience = launch {
				delay(BROWSE_ROW_PATIENCE_MS)
				row.late = true
				publish()
			}
			// As many as were loaded, so the focus far into a row keeps its card
			val limit = row.spec.pageSize.takeIf { it > 0 }?.let { maxOf(it, row.contents?.size ?: 0) }
			val page = row.spec.query.known?.let { BrowseRowPage(it) } ?: retrying(
				name = row.spec.key,
				finally = { BrowseRowPage(emptyList()) },
				onFailure = { row.failed = true },
			) {
				row.requestedAt = now()
				loader.load(row.spec.query, 0, limit)
			}
			patience.cancel()
			row.failed = false
			row.contents = page.contents
			row.total = page.total
			show(row)
		}
	}

	private fun loadPage(row: Row, index: Int) {
		val size = row.spec.pageSize
		val loaded = row.contents?.size ?: return
		if (size == 0 || loaded >= row.total || index < loaded - size * PAGE_AHEAD) return
		if (row.job?.isActive == true || row.pageJob?.isActive == true) return
		row.pageJob = viewModelScope.launch {
			// Not repeated here: the next step of the focus asks again
			val page = attempt(row.spec.key) { loader.load(row.spec.query, loaded, size) }.getOrNull() ?: return@launch
			row.total = if (page.contents.isEmpty()) loaded else page.total
			row.contents = row.contents.orEmpty() + page.contents
			show(row)
		}
	}

	/** Repeats [request] until it is answered, only while the screen is visible; [finally]: when the server refuses. */
	private suspend fun <T : Any> retrying(name: String, finally: () -> T, onFailure: () -> Unit, request: suspend () -> T): T {
		var failures = 0
		while (true) {
			val result = attempt(name, request)
			result.getOrNull()?.let { return it }
			if (result.exceptionOrNull()?.isFinalAnswer == true) return finally()
			onFailure()
			publish()
			delay(ROW_RETRY_DELAYS_MS[failures.coerceAtMost(ROW_RETRY_DELAYS_MS.lastIndex)])
			failures++
			visible.first { it }
		}
	}

	private suspend fun <T : Any> attempt(name: String, request: suspend () -> T): Result<T> = try {
		Result.success(request())
	} catch (error: CancellationException) {
		throw error
	} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
		Timber.w(error, "Unable to load %s of an overview", name)
		Result.failure(error)
	}

	private fun show(row: Row) {
		val factory = factory ?: return
		val cards = row.cards()
		val previous = if (row.builtWith === factory) row.entries else emptyList()
		val build = ++row.build
		viewModelScope.launch {
			val entries = withContext(workContext) {
				buildRowEntries(
					items = cards,
					previous = previous,
					id = { it.id },
					unchanged = { entry, content -> content.isShownBy(entry.row) },
					create = { content, key -> factory.entry(row.spec.cards, content, key) },
				)
			}
			if (row.build != build) return@launch
			row.builtWith = factory
			// An answer without news leaves the row as it is
			if (entries.size != row.entries.size || entries.indices.any { entries[it] !== row.entries[it] }) row.entries = entries
			publish()
			followFocus()
		}
	}

	private fun BrowseContent.isShownBy(row: BaseRowItem) = when (this) {
		is BrowseContent.Item -> row.baseItem == item
		is BrowseContent.Timer -> (row as? SeriesTimerInfoDtoBaseRowItem)?.seriesTimerInfo == timer
		is BrowseContent.Person -> (row as? BaseItemPersonBaseRowItem)?.person == person
		is BrowseContent.Chapter -> (row as? ChapterItemInfoBaseRowItem)?.chapterInfo == chapter
		is BrowseContent.Button -> (row as? GridButtonBaseRowItem)?.gridButton?.id == button.id
	}

	private fun publish() {
		val rows = rows
		// In their order: a row that still comes would push the ones below it away
		val shown = rows.orEmpty()
			.takeWhile { !it.isAwaited }
			.filter { it.entries.isNotEmpty() }
			.map { row ->
				// A day's title changes at midnight ("Tomorrow")
				val title = factory?.title(row.spec.title)
				row.shown?.takeIf { it.entries === row.entries && it.title == title } ?: ItemRow(
					key = row.spec.key,
					title = title,
					entries = row.entries,
					queryType = row.spec.query.queryType,
				).also { row.shown = it }
			}
		_column.value = shown
		_settled.value = rows != null && rows.none { it.isAwaited }

		_onlyButtons.value = rows != null && shown.isNotEmpty() &&
			rows.all { it.isEmpty || it.spec.query == BrowseRowQuery.Buttons }
		_status.value = when {
			shown.isNotEmpty() -> RowsStatus.READY
			rows == null -> if (sourceFailed) RowsStatus.UNREACHABLE else RowsStatus.LOADING
			// Rows far below are not asked for before the first ones have answered
			rows.any { it.requestedAt != null && !it.isEmpty && !it.failed } -> RowsStatus.LOADING
			rows.any { it.failed } -> RowsStatus.UNREACHABLE
			rows.any { !it.isEmpty } -> RowsStatus.LOADING
			else -> RowsStatus.EMPTY
		}
	}

	/** The screen is shown (again): shows deletions, refreshes the focused card and the rows whose content changed. */
	fun onResumed() {
		val first = returnJob == null
		visible.value = true
		removeDeleted()
		returnJob?.cancel()
		returnJob = viewModelScope.launch {
			if (!first) {
				focusedItem()?.let { refreshItem(it) }
				delay(ROW_RETURN_DELAY_MS)
				signals.awaitPlaybackReported()
				if (source.changing) loadRows()
				rows.orEmpty()
					// Items that came with the list of rows come anew with it: here they would be the old ones
					.filter { it.requestedAt != null && it.spec.query.known == null && (source.changing || isOutdated(it)) }
					.forEach(::load)
			}
			// Programs end while the screen stays open
			while (true) {
				delay(ON_NOW_CHECK_MS)
				visible.first { it }
				rows.orEmpty().filter { it.job?.isActive != true && it.hasPast() }.forEach(::load)
			}
		}
	}

	/** The SDK tells the times of a program in the local time of the device. */
	private fun Row.hasPast(): Boolean {
		val programs = spec.query as? BrowseRowQuery.Programs ?: return false
		val time = LocalDateTime.ofInstant(now(), ZoneId.systemDefault())
		return contents.orEmpty().any { it is BrowseContent.Item && programs.isPast(it.item, time) }
	}

	fun onPaused() {
		visible.value = false
	}

	private fun focusedItem(): UUID? {
		val focus = selector.focus ?: return null
		val key = focus.key ?: return null
		return column.value.findEntry(focus.rowKey, key)?.row?.itemId
	}

	private fun isOutdated(row: Row): Boolean {
		val requestedAt = row.requestedAt ?: return false
		if (row.hasPast()) return true
		if (row.spec.triggers.isEmpty()) return false
		return (row.spec.triggers + ChangeTriggerType.UserDataUpdate).any { trigger -> signals.last(trigger)?.isAfter(requestedAt) == true }
	}

	private fun removeDeleted() {
		val id = signals.deletedItemId() ?: return
		if (rows.orEmpty().none { row -> row.contents.orEmpty().any { it.isDeleted(id) } }) return
		change { contents -> contents.filterNot { it.isDeleted(id) } }
		signals.deletionHandled()
	}

	private fun BrowseContent.isDeleted(id: UUID) = if (this is BrowseContent.Item) item.isDeleted(id) else itemId == id

	private fun removeItem(id: UUID) = change { contents -> contents.filterNot { it.itemId == id } }

	/** Applies [change] to every row and shows the ones that are different afterwards. */
	private fun change(change: (List<BrowseContent>) -> List<BrowseContent>) = rows.orEmpty().forEach { row ->
		val contents = row.contents ?: return@forEach
		val changed = change(contents)
		if (changed == contents) return@forEach
		row.total -= contents.size - changed.size
		row.contents = changed
		show(row)
	}

	/** Played or favorite changed in the menu: the changed item in every row, not the focused one. */
	fun onItemChanged(id: UUID) {
		viewModelScope.launch {
			refreshItem(id)
			// It may not belong into its row any longer
			reloadOutdated()
		}
	}

	private suspend fun refreshItem(id: UUID) {
		if (rows.orEmpty().none { row -> row.contents.orEmpty().any { it.isRefreshable(id) } }) return
		val result = attempt("an item") { itemLoader.load(id) }
		val item = result.getOrNull()
		when {
			item != null -> change { contents -> contents.map { if (it.isRefreshable(id)) BrowseContent.Item(item) else it } }
			(result.exceptionOrNull() as? InvalidStatusException)?.status == NOT_FOUND -> removeItem(id)
		}
	}

	// A planned recording is no item of the server (yet), it would only be told that there is none
	private fun BrowseContent.isRefreshable(id: UUID) =
		this is BrowseContent.Item && item.id == id &&
			!(item.type == BaseItemKind.PROGRAM && item.locationType == LocationType.VIRTUAL)

	private companion object {
		const val NOT_FOUND = 404
	}
}
