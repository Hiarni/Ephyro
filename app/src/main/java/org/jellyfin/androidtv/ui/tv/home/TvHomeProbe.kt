package org.jellyfin.androidtv.ui.tv.home

import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.Density
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.constant.LiveTvOption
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
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.androidtv.ui.tv.card.CardModelFactory
import org.jellyfin.androidtv.ui.tv.card.ProvideCardEnvironment
import org.jellyfin.androidtv.util.KeyProcessor
import org.jellyfin.androidtv.util.perf.FrameRecorder
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Probe B of the rebuild: the home rows drawn in Compose, fed by the existing row loading. Turned on with
 * `adb shell dumpsys activity … MainActivity ephyro-dev home on`; the leanback rows stay the default.
 */
class TvHomeProbe(
	private val activity: FragmentActivity,
	scope: CoroutineScope,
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
	private val navigationRepository by inject<NavigationRepository>()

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

	private val _selectedItem = MutableStateFlow<BaseRowItem?>(null)
	val selectedItem: StateFlow<BaseRowItem?> = _selectedItem.asStateFlow()
	val focusedRow = mutableIntStateOf(-1)
	val focusRequester = FocusRequester()
	private val gap = userPreferences[UserPreferences.coverSpacing].coerceAtLeast(0)

	fun start() = source.start()
	fun stop() = source.stop()
	fun reload() = source.reload()

	private fun entry(row: Int, index: Int) = source.rows.value.getOrNull(row)?.let { it to it.entries.getOrNull(index) }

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
			if (item is GridButtonBaseRowItem) {
				when (item.gridButton.id) {
					LiveTvOption.LIVE_TV_GUIDE_OPTION_ID -> navigationRepository.navigate(Destinations.liveTvGuide)
					LiveTvOption.LIVE_TV_SCHEDULE_OPTION_ID -> navigationRepository.navigate(Destinations.liveTvSchedule)
					LiveTvOption.LIVE_TV_RECORDINGS_OPTION_ID -> navigationRepository.navigate(Destinations.liveTvRecordings)
					LiveTvOption.LIVE_TV_SERIES_OPTION_ID -> navigationRepository.navigate(Destinations.liveTvSeriesRecordings)
				}
				return@HomeRowActions
			}
			@Suppress("UNCHECKED_CAST")
			val adapter = homeRow.listRow.adapter as? MutableObjectAdapter<Any> ?: return@HomeRowActions
			itemLauncher.launch(item, adapter, activity)
		},
		onMenu = { row, index ->
			entry(row, index)?.second?.row?.let { keyProcessor.handleKey(KeyEvent.KEYCODE_MENU, it, activity) }
		},
		onPlay = { row, index ->
			val item = entry(row, index)?.second?.row
			item != null && keyProcessor.handleKey(KeyEvent.KEYCODE_MEDIA_PLAY, item, activity)
		},
	)

	@Composable
	fun Rows(modifier: Modifier = Modifier) {
		val rows by source.rows.collectAsState()
		val gap = remember { gap }
		ProvideCardEnvironment {
			TvHomeRows(
				rows = rows,
				focusedRow = focusedRow,
				gap = gap,
				actions = actions,
				focusRequester = focusRequester,
				modifier = modifier,
			)
		}
	}
}
