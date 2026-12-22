package org.jellyfin.androidtv.ui.home

import android.content.SharedPreferences
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import androidx.leanback.app.RowsSupportFragment
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.OnItemViewClickedListener
import androidx.leanback.widget.OnItemViewSelectedListener
import androidx.leanback.widget.Presenter
import androidx.leanback.widget.Row
import androidx.leanback.widget.RowPresenter
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.preference.PreferenceManager
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.constant.CustomMessage
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.constant.LiveTvOption
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.repository.CustomMessageRepository
import org.jellyfin.androidtv.data.repository.NotificationsRepository
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.browsing.CompositeClickedListener
import org.jellyfin.androidtv.ui.browsing.CompositeSelectedListener
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncher
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.ui.itemhandling.refreshItem
import org.jellyfin.androidtv.ui.itemhandling.refreshItemInRows
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.AudioEventListener
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.presentation.CardPresenter
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.androidtv.ui.presentation.PositionableListRowPresenter
import org.jellyfin.androidtv.util.KeyProcessor
import org.jellyfin.androidtv.util.perf.FrameRecorder
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.sockets.subscribe
import org.jellyfin.sdk.model.api.LibraryChangedMessage
import org.jellyfin.sdk.model.api.UserDataChangedMessage
import org.koin.android.ext.android.inject
import timber.log.Timber

private val SERVER_CHANGE_DEBOUNCE = 2.seconds

class HomeRowsFragment : RowsSupportFragment(), AudioEventListener, View.OnKeyListener {
	private val api by inject<ApiClient>()
	private val backgroundService by inject<BackgroundService>()
	private val playbackManager by inject<PlaybackManager>()
	private val mediaManager by inject<MediaManager>()
	private val notificationsRepository by inject<NotificationsRepository>()
	private val userRepository by inject<UserRepository>()
	private val userPreferences by inject<UserPreferences>()
	private val userSettingPreferences by inject<UserSettingPreferences>()
	private val userViewsRepository by inject<UserViewsRepository>()
	private val dataRefreshService by inject<DataRefreshService>()
	private val customMessageRepository by inject<CustomMessageRepository>()
	private val navigationRepository by inject<NavigationRepository>()
	private val itemLauncher by inject<ItemLauncher>()
	private val keyProcessor by inject<KeyProcessor>()
	private val preferencesRepository by inject<PreferencesRepository>()

	private val helper by lazy { HomeFragmentHelper(requireContext(), userRepository, userPreferences) }

	// Data
	// The selected item, shown large in the header above the rows (HomeHero)
	private val _selectedItem = MutableStateFlow<BaseRowItem?>(null)
	val selectedItem = _selectedItem.asStateFlow()
	private var currentItem: BaseRowItem?
		get() = _selectedItem.value
		set(value) {
			_selectedItem.value = value
		}
	private var currentRow: ListRow? = null
	private var justLoaded = true

	// The rows are built once, so switching "My media" on or off rebuilds the home screen to show the change right away
	private val libraryTilesListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
		if (key == UserPreferences.homeLibraryTilesEnabled.key) navigationRepository.reset(Destinations.home, clearHistory = true)
	}

	// Special rows
	private val notificationsRow by lazy { NotificationsHomeFragmentRow(lifecycleScope, notificationsRepository) }
	private val nowPlaying by lazy { HomeFragmentNowPlayingRow(lifecycleScope, playbackManager, mediaManager) }

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)

		// The header above takes part of the screen: keep the selected row at the top of the remaining area,
		// so its title stays visible instead of being centred and cut off
		setAlignment((ROW_ALIGN_TOP_DP * resources.displayMetrics.density).toInt())
		verticalGridView?.apply {
			clipToPadding = false
			clipChildren = false
		}
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)

		PreferenceManager.getDefaultSharedPreferences(requireContext()).registerOnSharedPreferenceChangeListener(libraryTilesListener)

		adapter = MutableObjectAdapter<Row>(PositionableListRowPresenter())

		lifecycleScope.launch(Dispatchers.IO) {
			val currentUser = withTimeout(30.seconds) {
				userRepository.currentUser.filterNotNull().first()
			}

			// Start out with default sections
			val homesections = userSettingPreferences.activeHomesections

			// Make sure the rows are empty
			val rows = mutableListOf<Pair<HomeSectionType, HomeFragmentRow>>()

			// Check for coroutine cancellation
			if (!isActive) return@launch

			// Libraries are needed for "latest media" and to prepare their display preferences, so opening
			// a library later doesn't wait for the server on the main thread
			val views = try {
				userViewsRepository.views.first()
			} catch (err: ApiClientException) {
				Timber.w(err, "Unable to load libraries for prefetching")
				null
			}
			views?.mapNotNull { it.displayPreferencesId }?.let(preferencesRepository::prefetchLibraryPreferences)

			// Actually add the sections
			for (section in homesections) when (section) {
				HomeSectionType.LATEST_MEDIA -> rows.add(section to helper.loadRecentlyAdded(views ?: userViewsRepository.views.first()))
				// The libraries are in the toolbar at the top, so the tile row only shows when the user turned it on
				HomeSectionType.LIBRARY_TILES_SMALL -> if (userPreferences[UserPreferences.homeLibraryTilesEnabled]) rows.add(section to HomeFragmentViewsRow(small = false))
				HomeSectionType.LIBRARY_BUTTONS -> if (userPreferences[UserPreferences.homeLibraryTilesEnabled]) rows.add(section to HomeFragmentViewsRow(small = true))
				HomeSectionType.RESUME -> rows.add(section to helper.loadResumeVideo())
				HomeSectionType.RESUME_AUDIO -> rows.add(section to helper.loadResumeAudio())
				HomeSectionType.RESUME_BOOK -> Unit // Books are not (yet) supported
				HomeSectionType.ACTIVE_RECORDINGS -> rows.add(section to helper.loadLatestLiveTvRecordings())
				HomeSectionType.NEXT_UP -> rows.add(section to helper.loadNextUp())
				HomeSectionType.LIVE_TV -> if (currentUser.policy?.enableLiveTvAccess == true) {
					rows.add(section to HomeFragmentLiveTVRow(requireActivity(), userRepository))
					rows.add(section to helper.loadOnNow())
				}

				HomeSectionType.NONE -> Unit
			}

			// Add sections to layout
			withContext(Dispatchers.Main) {
				val cardPresenter = CardPresenter()

				// Add rows in order
				notificationsRow.addToRowsAdapter(requireContext(), cardPresenter, adapter as MutableObjectAdapter<Row>)
				nowPlaying.addToRowsAdapter(requireContext(), cardPresenter, adapter as MutableObjectAdapter<Row>)
				@Suppress("UNCHECKED_CAST")
				val sectionRowsAdapter = adapter as MutableObjectAdapter<Row>
				for ((section, row) in rows) {
					val before = sectionRowsAdapter.size()
					row.addToRowsAdapter(requireContext(), cardPresenter, sectionRowsAdapter)
					// Remember which row this is, the backdrop can be turned off per row; the "Latest in …" rows come in the
					// order of their libraries
					val latestViews = (row as? HomeFragmentLatestRow)?.includedViews()
					for (i in before until sectionRowsAdapter.size()) sectionRowsAdapter.get(i)?.let {
						val library = latestViews?.getOrNull(i - before)
						rowKeys[it] = if (library != null) HomeBackdrop.latestKey(library.id) else HomeBackdrop.homeKey(section)
					}
				}

				// Wire up Live TV sibling rows so the On Now row removes the buttons row when empty
				@Suppress("UNCHECKED_CAST")
				val rowsAdapter = adapter as MutableObjectAdapter<Row>
				for (i in 0 until rowsAdapter.size()) {
					val listRow = rowsAdapter.get(i) as? ListRow ?: continue
					val itemAdapter = listRow.adapter as? ItemRowAdapter ?: continue
					if (itemAdapter.queryType == QueryType.LiveTvProgram && i > 0) {
						val previousRow = rowsAdapter.get(i - 1)
						if (previousRow != null) itemAdapter.setSiblingRow(previousRow)
					}
				}
			}
		}

		onItemViewClickedListener = CompositeClickedListener().apply {
			registerListener(ItemViewClickedListener())
			registerListener(notificationsRow::onItemClicked)
		}

		onItemViewSelectedListener = CompositeSelectedListener().apply {
			registerListener(ItemViewSelectedListener())
		}

		customMessageRepository.message
			.flowWithLifecycle(lifecycle, Lifecycle.State.RESUMED)
			.onEach { message ->
				when (message) {
					// The changed item, not the focused one: the focus may have moved on while the server took the change
					is CustomMessage.RefreshCurrentItem ->
						adapter?.let { rows -> refreshItemInRows(rows, api, this@HomeRowsFragment, message.itemId) }
					else -> Unit
				}
			}.launchIn(lifecycleScope)

		lifecycleScope.launch {
			lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
				// The server sends these in bursts (a library scan, every progress report after playback):
				// reload all rows once when the burst is over instead of once per message
				val serverChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

				api.webSocket.subscribe<UserDataChangedMessage>()
					.onEach { serverChanges.tryEmit(Unit) }
					.launchIn(this)

				api.webSocket.subscribe<LibraryChangedMessage>()
					.onEach { serverChanges.tryEmit(Unit) }
					.launchIn(this)

				@OptIn(FlowPreview::class)
				serverChanges
					.debounce(SERVER_CHANGE_DEBOUNCE)
					.onEach { refreshRows(force = true, delayed = false) }
					.launchIn(this)
			}
		}

		// Subscribe to Audio messages
		mediaManager.addAudioEventListener(this)
	}

	override fun onKey(v: View?, keyCode: Int, event: KeyEvent?): Boolean {
		if (event?.action != KeyEvent.ACTION_UP) return false
		return keyProcessor.handleKey(keyCode, currentItem, activity)
	}

	override fun onResume() {
		super.onResume()

		//React to deletion
		if (currentRow != null && currentItem != null && currentItem?.baseItem != null && currentItem!!.baseItem!!.id == dataRefreshService.lastDeletedItemId) {
			(currentRow!!.adapter as ItemRowAdapter).remove(currentItem)
			currentItem = null
			dataRefreshService.lastDeletedItemId = null
		}

		if (!justLoaded) {
			//Re-retrieve anything that needs it but delay slightly so we don't take away gui landing
			refreshCurrentItem()
			refreshRows()
		} else {
			justLoaded = false
		}

		// Update audio queue
		Timber.i("Updating audio queue in HomeFragment (onResume)")
		nowPlaying.update(requireContext(), adapter as MutableObjectAdapter<Row>)
	}

	override fun onQueueStatusChanged(hasQueue: Boolean) {
		if (activity == null || requireActivity().isFinishing) return

		Timber.i("Updating audio queue in HomeFragment (onQueueStatusChanged)")
		nowPlaying.update(requireContext(), adapter as MutableObjectAdapter<Row>)
	}

	fun reloadRows() = refreshRows(force = true, delayed = false)

	private fun refreshRows(force: Boolean = false, delayed: Boolean = true) {
		// Runs on the main thread: the row adapters are not thread-safe, and Retrieve() loads in the background itself
		lifecycleScope.launch {
			if (delayed) delay(1.5.seconds)

			// Reloaded rows may hold other items than the ones prefetched before
			if (force) prefetchedRows.clear()
			repeat(adapter.size()) { i ->
				val rowAdapter = (adapter[i] as? ListRow)?.adapter as? ItemRowAdapter
				if (force) rowAdapter?.Retrieve()
				else if (rowAdapter?.ReRetrieveIfNeeded() == true) prefetchedRows.remove(adapter[i])
			}
		}
	}

	private fun refreshCurrentItem() {
		val adapter = currentRow?.adapter as? ItemRowAdapter ?: return
		val item = currentItem ?: return

		Timber.i("Refresh item ${item.getFullName(requireContext())}")
		adapter.refreshItem(api, this, item)
	}

	override fun onDestroy() {
		super.onDestroy()

		PreferenceManager.getDefaultSharedPreferences(requireContext()).unregisterOnSharedPreferenceChangeListener(libraryTilesListener)

		mediaManager.removeAudioEventListener(this)
	}

	private inner class ItemViewClickedListener : OnItemViewClickedListener {
		override fun onItemClicked(
			itemViewHolder: Presenter.ViewHolder?,
			item: Any?,
			rowViewHolder: RowPresenter.ViewHolder?,
			row: Row?,
		) {
			if (item is GridButton) {
				when (item.id) {
					LiveTvOption.LIVE_TV_GUIDE_OPTION_ID -> navigationRepository.navigate(Destinations.liveTvGuide)
					LiveTvOption.LIVE_TV_SCHEDULE_OPTION_ID -> navigationRepository.navigate(Destinations.liveTvSchedule)
					LiveTvOption.LIVE_TV_RECORDINGS_OPTION_ID -> navigationRepository.navigate(Destinations.liveTvRecordings)
					LiveTvOption.LIVE_TV_SERIES_OPTION_ID -> navigationRepository.navigate(Destinations.liveTvSeriesRecordings)
				}
			}

			if (item !is BaseRowItem) return
			if (row !is ListRow) return
			@Suppress("UNCHECKED_CAST")
			itemLauncher.launch(item, row.adapter as MutableObjectAdapter<Any>, requireContext())
		}
	}

	private inner class ItemViewSelectedListener : OnItemViewSelectedListener {
		override fun onItemSelected(
			itemViewHolder: Presenter.ViewHolder?,
			item: Any?,
			rowViewHolder: RowPresenter.ViewHolder?,
			row: Row?,
		) {
			FrameRecorder.markStep()
			if (item !is BaseRowItem) {
				currentItem = null
				//fill in default background
				backgroundService.clearBackgrounds()
			} else {
				currentItem = item
				currentRow = row as ListRow

				val itemRowAdapter = row.adapter as? ItemRowAdapter
				itemRowAdapter?.loadMoreItemsIfNeeded(itemRowAdapter.indexOf(item))

				// Sharp: on the home screen the backdrop belongs to the header and fades out towards the rows
				if (HomeBackdrop.isHomeRowEnabled(userPreferences, rowKeys[row])) backgroundService.setBackground(item.baseItem, sharp = true)
				else backgroundService.clearBackgrounds()
				prefetchRowBelow(row)
			}
		}
	}

	// Rows whose images were already prefetched, so moving within a row does not repeat it
	private val prefetchedRows = java.util.WeakHashMap<Row, Unit>()

	// The backdrop key of each row (see HomeBackdrop), for the backdrop setting per row
	private val rowKeys = java.util.WeakHashMap<Row, String>()

	private fun prefetchRowBelow(row: Row) {
		@Suppress("UNCHECKED_CAST")
		val rowIndex = (adapter as MutableObjectAdapter<Row>).indexOf(row)
		if (rowIndex < 0 || rowIndex + 1 >= adapter.size()) return
		val nextRow = adapter.get(rowIndex + 1) as? ListRow ?: return
		val nextAdapter = nextRow.adapter ?: return
		// An empty row is still loading: try again on the next selection
		if (nextAdapter.size() == 0 || prefetchedRows.put(nextRow, Unit) != null) return

		val presenter = nextAdapter.presenterSelector?.getPresenter(nextAdapter.get(0)) as? CardPresenter ?: return
		val items = (0 until minOf(nextAdapter.size(), PREFETCH_ITEMS)).map { nextAdapter.get(it) }
		presenter.prefetchImages(requireContext(), items)
	}
}

// A row on a 1080p screen shows about seven cards
private const val PREFETCH_ITEMS = 8
private const val ROW_ALIGN_TOP_DP = 36
