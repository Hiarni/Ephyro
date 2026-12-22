package org.jellyfin.androidtv.ui.tv.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.Density
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.constant.CustomMessage
import org.jellyfin.androidtv.data.repository.CustomMessageRepository
import org.jellyfin.androidtv.data.repository.NotificationsRepository
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.ui.home.HomeBackdrop
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.GridButtonBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncher
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.ui.itemhandling.LaunchContext
import org.jellyfin.androidtv.ui.itemhandling.refreshItemInRows
import org.jellyfin.androidtv.ui.tv.card.CardModelFactory
import org.jellyfin.androidtv.ui.tv.card.ProvideCardEnvironment
import org.jellyfin.androidtv.ui.tv.focus.TvFocusViewModel
import org.jellyfin.androidtv.ui.tv.menu.TvItemMenus
import org.jellyfin.androidtv.util.KeyProcessor
import org.jellyfin.androidtv.util.newMessages
import org.jellyfin.androidtv.util.perf.FrameRecorder
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Probe B of the rebuild: the home rows drawn in Compose, fed by the existing row loading. Turned on with
 * `adb shell dumpsys activity … MainActivity ephyro-dev home on`; the leanback rows stay the default. [focus] keeps
 * the focused row and card and the scroll positions while the home screen's view is away (details page and back).
 */
class TvHomeProbe(
	private val activity: FragmentActivity,
	scope: CoroutineScope,
	private val focus: TvFocusViewModel,
) : KoinComponent {
	private val api by inject<ApiClient>()
	private val userRepository by inject<UserRepository>()
	private val userPreferences by inject<UserPreferences>()
	private val userSettingPreferences by inject<UserSettingPreferences>()
	private val userViewsRepository by inject<UserViewsRepository>()
	private val preferencesRepository by inject<PreferencesRepository>()
	private val backgroundService by inject<BackgroundService>()
	private val itemLauncher by inject<ItemLauncher>()
	private val keyProcessor by inject<KeyProcessor>()
	private val customMessageRepository by inject<CustomMessageRepository>()
	private val menus by lazy { TvItemMenus(keyProcessor, activity) }
	private val notificationsRepository by inject<NotificationsRepository>()

	private val source = HomeRowsSource(
		context = activity,
		scope = scope,
		factory = CardModelFactory(
			context = activity.applicationContext,
			api = api,
			density = Density(activity.resources.displayMetrics.density, activity.resources.configuration.fontScale),
			watchedIndicator = userPreferences[UserPreferences.watchedIndicatorBehavior],
			lightMode = userPreferences[UserPreferences.lightModeEnabled],
		),
		userRepository = userRepository,
		userPreferences = userPreferences,
		userSettingPreferences = userSettingPreferences,
		userViewsRepository = userViewsRepository,
		preferencesRepository = preferencesRepository,
	)

	// Only touched by the combine below, one change after the other
	private var specialOrder = emptyList<HomeSpecialRow>()

	/** All rows of the column: the special rows on top (only while they have something to show), then the sections. */
	private val columnRows: StateFlow<List<HomeColumnRow>> =
		combine(source.rows, notificationsRepository.notifications) { sections, notifications ->
			val notificationsRow = HomeNotifications.row(notifications)
			val present = if (notificationsRow != null) setOf(HomeSpecialRow.NOTIFICATIONS) else emptySet()
			specialOrder = HomeSpecialRows.order(specialOrder, present)
			HomeNotifications.column(
				order = specialOrder,
				specialRows = { special -> if (special == HomeSpecialRow.NOTIFICATIONS) notificationsRow else null },
				sections = sections,
			)
		}.stateIn(scope, SharingStarted.Eagerly, emptyList())

	private val _selectedItem = MutableStateFlow<BaseRowItem?>(null)
	val selectedItem: StateFlow<BaseRowItem?> = _selectedItem.asStateFlow()
	val focusedRow = mutableIntStateOf(-1)
	val focusRequester = FocusRequester()
	private val moved = mutableStateOf(false)
	private val gap = userPreferences[UserPreferences.coverSpacing].coerceAtLeast(0)

	fun start() = source.start()
	fun stop() = source.stop()
	fun reload() = source.reload()

	/**
	 * Refreshes the card of an item changed from the menu (favorite, played) in every row: the focus may have moved on
	 * while the server took the change. The rows follow their leanback adapters, so the new card shows up by itself.
	 */
	fun followItemChanges(owner: LifecycleOwner) {
		customMessageRepository.newMessages(owner.lifecycle)
			.onEach { message ->
				if (message is CustomMessage.RefreshCurrentItem) refreshItemInRows(source.rowsAdapter, api, owner, message.itemId)
			}.launchIn(owner.lifecycleScope)
	}

	private fun entry(row: Int, index: Int) =
		(columnRows.value.getOrNull(row) as? HomeRowUi)?.let { it to it.entries.getOrNull(index) }

	private val actions = HomeRowActions(
		onFocused = { row, index ->
			FrameRecorder.markStep()
			focusedRow.intValue = row
			val (homeRow, entry) = entry(row, index) ?: return@HomeRowActions
			val item = entry?.row
			if (item == null || item is GridButtonBaseRowItem) {
				_selectedItem.value = null
				backgroundService.clearBackgrounds()
				return@HomeRowActions
			}
			_selectedItem.value = item
			val adapter = homeRow.listRow.adapter as? ItemRowAdapter
			adapter?.loadMoreItemsIfNeeded(index)
			if (HomeBackdrop.isHomeRowEnabled(userPreferences, homeRow.backdropKey)) backgroundService.setBackground(item.baseItem, sharp = true)
			else backgroundService.clearBackgrounds()
		},
		onClick = { row, index ->
			val (homeRow, entry) = entry(row, index) ?: return@HomeRowActions
			val item = entry?.row ?: return@HomeRowActions
			// Music plays the row from the clicked track on, photos follow the query of the row
			val query = homeRow.listRow.adapter as? ItemRowAdapter
			val launchContext = LaunchContext(homeRow.entries.map { it.row }, index, query?.queryType, query?.sortBy, query?.sortOrder)
			itemLauncher.launch(item, launchContext, activity)
		},
		onMenu = { row, index, anchor -> menus.onMenu(entry(row, index)?.second?.row, anchor) },
		onPlay = { row, index, anchor -> menus.onPlay(entry(row, index)?.second?.row, anchor) },
		takesPlay = { row, index -> menus.takesPlay(entry(row, index)?.second?.row) },
		onNotificationFocused = { row ->
			focusedRow.intValue = row
			_selectedItem.value = null
			backgroundService.clearBackgrounds()
		},
		onNotificationClick = { card ->
			notificationsRepository.dismissNotification(card.notification)
		},
	)

	@Composable
	fun Rows(modifier: Modifier = Modifier) {
		val rows by columnRows.collectAsState()
		val gap = remember { gap }
		ProvideCardEnvironment {
			TvHomeRows(
				rows = rows,
				focusedRow = focusedRow,
				gap = gap,
				actions = actions,
				focusRequester = focusRequester,
				column = focus.list,
				rowMemories = focus.rows,
				moved = moved,
				menus = menus,
				modifier = modifier,
			)
		}
	}
}
