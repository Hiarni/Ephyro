package org.jellyfin.androidtv.ui.tv.home

import android.app.Activity
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.ObjectAdapter
import androidx.leanback.widget.Row
import java.util.IdentityHashMap
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.home.HomeBackdrop
import org.jellyfin.androidtv.ui.home.HomeFragmentHelper
import org.jellyfin.androidtv.ui.home.HomeFragmentLatestRow
import org.jellyfin.androidtv.ui.home.HomeFragmentLiveTVRow
import org.jellyfin.androidtv.ui.home.HomeFragmentRow
import org.jellyfin.androidtv.ui.home.HomeFragmentViewsRow
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.GridButtonBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.ui.presentation.CardPresenter
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.androidtv.ui.presentation.PositionableListRowPresenter
import org.jellyfin.androidtv.ui.tv.card.CardListStyle
import org.jellyfin.androidtv.ui.tv.card.CardModel
import org.jellyfin.androidtv.ui.tv.card.CardModelFactory
import org.jellyfin.sdk.api.client.exception.ApiClientException
import timber.log.Timber

/** One card of a home row. */
class HomeEntry(val row: BaseRowItem, val model: CardModel)

/** One row of the home screen's column: a section row or a row above them (notifications). */
sealed interface HomeColumnRow {
	val key: String
}

/** One home row as the Compose screen shows it. */
class HomeRowUi(
	override val key: String,
	val title: String?,
	val entries: List<HomeEntry>,
	/** The leanback row behind it: its adapter loads and refreshes the row and tells its query to the item launcher. */
	val listRow: ListRow,
	val backdropKey: String?,
) : HomeColumnRow

/**
 * The rows of the home screen for the Compose probe. It builds the very same rows as HomeRowsFragment (same
 * sections, queries, cache and refresh) and follows their leanback adapters, turning their items into card models
 * off the main thread. The rebuild of the row loading itself is part of stage 2.
 */
class HomeRowsSource(
	private val context: Activity,
	private val scope: CoroutineScope,
	private val factory: CardModelFactory,
	private val userRepository: UserRepository,
	private val userPreferences: UserPreferences,
	private val userSettingPreferences: UserSettingPreferences,
	private val userViewsRepository: UserViewsRepository,
	private val preferencesRepository: PreferencesRepository,
) {
	private val _rows = MutableStateFlow<List<HomeRowUi>>(emptyList())
	val rows: StateFlow<List<HomeRowUi>> = _rows.asStateFlow()

	val rowsAdapter = MutableObjectAdapter<Row>(PositionableListRowPresenter())
	private val backdropKeys = IdentityHashMap<Row, String>()
	private val rowModels = IdentityHashMap<Row, List<HomeEntry>>()
	private val observed = IdentityHashMap<ObjectAdapter, ObjectAdapter.DataObserver>()
	private val versions = IdentityHashMap<Row, Int>()
	// Stable list keys: a row keeps its key for as long as it lives
	private val rowIds = IdentityHashMap<Row, Int>()
	private var nextRowId = 0

	private val rowsObserver = object : ObjectAdapter.DataObserver() {
		override fun onChanged() = publish()
	}

	fun start() {
		rowsAdapter.registerObserver(rowsObserver)
		scope.launch(Dispatchers.IO) {
			val currentUser = withTimeout(30.seconds) { userRepository.currentUser.filterNotNull().first() }
			val helper = HomeFragmentHelper(context, userRepository, userPreferences)
			val views = try {
				userViewsRepository.views.first()
			} catch (err: ApiClientException) {
				Timber.w(err, "Unable to load libraries for prefetching")
				null
			}
			views?.mapNotNull { it.displayPreferencesId }?.let(preferencesRepository::prefetchLibraryPreferences)

			val sections = mutableListOf<Pair<HomeSectionType, HomeFragmentRow>>()
			for (section in userSettingPreferences.activeHomesections) when (section) {
				HomeSectionType.LATEST_MEDIA -> sections.add(section to helper.loadRecentlyAdded(views ?: userViewsRepository.views.first()))
				HomeSectionType.LIBRARY_TILES_SMALL -> if (userPreferences[UserPreferences.homeLibraryTilesEnabled]) sections.add(section to HomeFragmentViewsRow(small = false))
				HomeSectionType.LIBRARY_BUTTONS -> if (userPreferences[UserPreferences.homeLibraryTilesEnabled]) sections.add(section to HomeFragmentViewsRow(small = true))
				HomeSectionType.RESUME -> sections.add(section to helper.loadResumeVideo())
				HomeSectionType.RESUME_AUDIO -> sections.add(section to helper.loadResumeAudio())
				HomeSectionType.RESUME_BOOK -> Unit
				HomeSectionType.ACTIVE_RECORDINGS -> sections.add(section to helper.loadLatestLiveTvRecordings())
				HomeSectionType.NEXT_UP -> sections.add(section to helper.loadNextUp())
				HomeSectionType.LIVE_TV -> if (currentUser.policy?.enableLiveTvAccess == true) {
					sections.add(section to HomeFragmentLiveTVRow(context, userRepository))
					sections.add(section to helper.loadOnNow())
				}

				HomeSectionType.NONE -> Unit
			}

			withContext(Dispatchers.Main) {
				val cardPresenter = CardPresenter()
				for ((section, row) in sections) {
					val before = rowsAdapter.size()
					row.addToRowsAdapter(context, cardPresenter, rowsAdapter)
					val latestViews = (row as? HomeFragmentLatestRow)?.includedViews()
					for (i in before until rowsAdapter.size()) rowsAdapter.get(i)?.let {
						val library = latestViews?.getOrNull(i - before)
						backdropKeys[it] = if (library != null) HomeBackdrop.latestKey(library.id) else HomeBackdrop.homeKey(section)
					}
				}
				for (i in 0 until rowsAdapter.size()) {
					val itemAdapter = (rowsAdapter.get(i) as? ListRow)?.adapter as? ItemRowAdapter ?: continue
					if (itemAdapter.queryType == QueryType.LiveTvProgram && i > 0) rowsAdapter.get(i - 1)?.let(itemAdapter::setSiblingRow)
				}
				publish()
			}
		}
	}

	fun stop() {
		rowsAdapter.unregisterObserver(rowsObserver)
		observed.forEach { (adapter, observer) -> adapter.unregisterObserver(observer) }
		observed.clear()
	}

	/** Reloads every row (toolbar Home pressed on the home screen, server changes). */
	fun reload() {
		for (i in 0 until rowsAdapter.size()) ((rowsAdapter.get(i) as? ListRow)?.adapter as? ItemRowAdapter)?.Retrieve()
	}

	// Main thread: the leanback adapters are not thread-safe
	private fun publish() {
		val listRows = (0 until rowsAdapter.size()).mapNotNull { rowsAdapter.get(it) as? ListRow }
		for (listRow in listRows) {
			val adapter = listRow.adapter ?: continue
			if (adapter !in observed) {
				val observer = object : ObjectAdapter.DataObserver() {
					override fun onChanged() = rebuild(listRow)
					override fun onItemRangeChanged(positionStart: Int, itemCount: Int) = rebuild(listRow)
					override fun onItemRangeInserted(positionStart: Int, itemCount: Int) = rebuild(listRow)
					override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) = rebuild(listRow)
					override fun onItemMoved(fromPosition: Int, toPosition: Int) = rebuild(listRow)
				}
				adapter.registerObserver(observer)
				observed[adapter] = observer
				rebuild(listRow)
			}
		}
		_rows.value = listRows.map { listRow ->
			HomeRowUi(
				key = "row-${rowIds.getOrPut(listRow) { nextRowId++ }}",
				title = listRow.headerItem?.name,
				entries = rowModels[listRow].orEmpty(),
				listRow = listRow,
				backdropKey = backdropKeys[listRow],
			)
		}.filter { it.entries.isNotEmpty() }
	}

	private fun rebuild(listRow: ListRow) {
		val adapter = listRow.adapter ?: return
		val version = (versions[listRow] ?: 0) + 1
		versions[listRow] = version
		val items = (0 until adapter.size()).mapNotNull { adapter.get(it) }
		val presenters = items.map { adapter.getPresenter(it) }
		scope.launch {
			val entries = withContext(Dispatchers.Default) {
				val keys = HashSet<String>()
				items.mapIndexedNotNull { index, item ->
					val row = when (item) {
						is BaseRowItem -> item
						is GridButton -> GridButtonBaseRowItem(item)
						else -> return@mapIndexedNotNull null
					}
					val presenter = presenters[index] as? CardPresenter
					val style = if (presenter != null) CardListStyle(
						imageType = presenter.imageType,
						staticHeight = presenter.staticHeight,
						uniformAspect = presenter.uniformAspect,
						showInfo = presenter.showInfo,
					) else CardListStyle(staticHeight = GRID_BUTTON_HEIGHT)
					// Keys must be unique within the row; an item twice in a row gets its position appended
					val base = row.itemId?.toString() ?: "pos-$index"
					val key = if (keys.add(base)) base else "$base-$index"
					HomeEntry(row, factory.create(row, style, key))
				}
			}
			if (versions[listRow] != version) return@launch
			rowModels[listRow] = entries
			publish()
		}
	}

	private companion object {
		const val GRID_BUTTON_HEIGHT = 140
	}
}
