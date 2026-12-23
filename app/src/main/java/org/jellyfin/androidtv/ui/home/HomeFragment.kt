package org.jellyfin.androidtv.ui.home

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.fragment.compose.content
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil3.ImageLoader
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.constant.CustomMessage
import org.jellyfin.androidtv.data.repository.CustomMessageRepository
import org.jellyfin.androidtv.data.repository.NotificationsRepository
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.GridButtonBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncher
import org.jellyfin.androidtv.ui.settings.compat.SettingsViewModel
import org.jellyfin.androidtv.ui.tv.card.CardImagePrefetcher
import org.jellyfin.androidtv.ui.tv.card.ProvideCardEnvironment
import org.jellyfin.androidtv.ui.tv.focus.TvFocusViewModel
import org.jellyfin.androidtv.ui.tv.home.CardHomeRowFactory
import org.jellyfin.androidtv.ui.tv.home.HomeNotificationCards
import org.jellyfin.androidtv.ui.tv.home.HomeNotificationsRow
import org.jellyfin.androidtv.ui.tv.home.HomeSelection
import org.jellyfin.androidtv.ui.tv.home.HomeStatus
import org.jellyfin.androidtv.ui.tv.home.HomeViewModel
import org.jellyfin.androidtv.ui.tv.menu.TvItemMenus
import org.jellyfin.androidtv.ui.tv.rows.ItemRowActions
import org.jellyfin.androidtv.ui.tv.rows.RowPrefetcher
import org.jellyfin.androidtv.ui.tv.rows.TvRows
import org.jellyfin.androidtv.ui.tv.rows.TvRowsState
import org.jellyfin.androidtv.util.KeyProcessor
import org.jellyfin.androidtv.util.newMessages
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.activityViewModel
import org.koin.androidx.viewmodel.ext.android.viewModel

/**
 * The home screen: toolbar, header of the selected item and the rows of [HomeViewModel]. The focused row and card and
 * all scroll positions live in [TvFocusViewModel], so they survive the trip to a details page and back.
 */
class HomeFragment : Fragment() {
	private val api by inject<ApiClient>()
	private val sessionRepository by inject<SessionRepository>()
	private val serverRepository by inject<ServerRepository>()
	private val notificationRepository by inject<NotificationsRepository>()
	private val customMessageRepository by inject<CustomMessageRepository>()
	private val userPreferences by inject<UserPreferences>()
	private val backgroundService by inject<BackgroundService>()
	private val itemLauncher by inject<ItemLauncher>()
	private val keyProcessor by inject<KeyProcessor>()
	private val imageLoader by inject<ImageLoader>()
	private val settingsViewModel by activityViewModel<SettingsViewModel>()
	private val focusMemory by viewModels<TvFocusViewModel>()
	private val viewModel by viewModel<HomeViewModel>()

	// Developer switch "home off": the leanback rows
	private val compose by lazy { userPreferences[UserPreferences.composeHomeEnabled] }

	private val menus by lazy { TvItemMenus(keyProcessor, requireActivity()) }
	private val rowsState by lazy { TvRowsState(focusMemory.list, focusMemory.rows) }
	private val prefetcher by lazy {
		RowPrefetcher(CardImagePrefetcher(requireContext().applicationContext, imageLoader), focusMemory.rows)
	}
	private val gap = mutableIntStateOf(0)
	private var factory: CardHomeRowFactory? = null

	private val actions by lazy {
		ItemRowActions(
			context = requireActivity(),
			rows = { viewModel.column.value },
			itemLauncher = itemLauncher,
			menus = menus,
			owner = { viewLifecycleOwner },
			focused = { rowKey, key ->
				viewModel.onFocused(rowKey, key)
				prefetcher.onRow(viewModel.column.value, rowKey)
			},
		)
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		if (!compose) return
		applySettings()

		// The settings lie over the home screen: what changed there shows once they close
		settingsViewModel.visible
			.drop(1)
			.filter { !it }
			.onEach {
				applySettings()
				viewModel.refreshSettings()
			}
			.launchIn(lifecycleScope)

		// Header and backdrop follow the same delayed selection, not every card a held key passes
		lifecycleScope.launch {
			repeatOnLifecycle(Lifecycle.State.RESUMED) {
				viewModel.selection.filterNotNull().collect(::showBackdrop)
			}
		}

		// Favorite or played set from the menu: the changed card, not the focused one (the focus may have moved on)
		customMessageRepository.newMessages(lifecycle)
			.onEach { message -> if (message is CustomMessage.RefreshCurrentItem) viewModel.onItemChanged(message.itemId) }
			.launchIn(lifecycleScope)
	}

	/** The preferences the cards are built from; the cards are built again only when one of them changed. */
	private fun applySettings() {
		gap.intValue = userPreferences[UserPreferences.coverSpacing].coerceAtLeast(0)
		val density = Density(resources.displayMetrics.density, resources.configuration.fontScale)
		val lightMode = userPreferences[UserPreferences.lightModeEnabled]
		val current = factory
		if (current != null && current.density == density && current.lightMode == lightMode) return
		factory = CardHomeRowFactory(requireContext(), api, density, lightMode).also(viewModel::setFactory)
	}

	private fun showBackdrop(selection: HomeSelection) {
		val item = selection.entry?.row?.baseItem
		// Sharp: on the home screen the backdrop belongs to the header and fades out towards the rows
		if (item != null && HomeBackdrop.isHomeRowEnabled(userPreferences, selection.backdropKey)) {
			backgroundService.setBackground(item, sharp = true)
		} else {
			backgroundService.clearBackgrounds()
		}
	}

	override fun onResume() {
		super.onResume()
		if (!compose) return
		applySettings()
		viewModel.onResumed()
	}

	override fun onPause() {
		super.onPause()
		if (compose) viewModel.onPaused()
	}

	override fun onDestroyView() {
		super.onDestroyView()
		if (compose) prefetcher.cancel()
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	) = content {
		if (compose) Home() else LeanbackHome()
	}

	@Composable
	private fun Home() {
		val toolbarFocus = remember { FocusRequester() }
		val items = remember { viewModel.selection.map { selection -> selection?.entry?.row?.takeUnless { it is GridButtonBaseRowItem } } }

		HomeFrame(items = items, onReload = viewModel::reload, toolbarFocus = toolbarFocus) {
			val rows by viewModel.column.collectAsState()
			val status by viewModel.status.collectAsState()
			val focusToolbar = remember { { runCatching { toolbarFocus.requestFocus() }.getOrDefault(false) } }

			Box(modifier = Modifier.fillMaxSize()) {
				ProvideCardEnvironment {
					TvRows(
						rows = rows,
						state = rowsState,
						gap = gap.intValue,
						actions = actions,
						menus = menus,
						fallbackFocus = focusToolbar,
						modifier = Modifier.fillMaxSize(),
					) { row ->
						if (row is HomeNotificationsRow) HomeNotificationCards(
							row = row,
							onFocused = { rowKey -> actions.onFocused(rowKey, null) },
							onClick = { card -> notificationRepository.dismissNotification(card.notification) },
						)
					}
				}
				if (rows.isEmpty()) HomeMessage(status, focusToolbar)
			}
		}
	}

	/** Said in place of the rows when there are none; the toolbar then has the focus, so the remote still works. */
	@Composable
	private fun HomeMessage(status: HomeStatus, focusToolbar: () -> Boolean) {
		val text = when (status) {
			HomeStatus.EMPTY -> stringResource(R.string.lbl_no_items)
			HomeStatus.UNREACHABLE -> stringResource(R.string.server_connection_failed)
			HomeStatus.LOADING,
			HomeStatus.READY -> return
		}
		LaunchedEffect(Unit) { focusToolbar() }
		Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
			Text(text = text, fontSize = 18.sp, color = EphyroColors.Text)
		}
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)

		sessionRepository.currentSession
			.flowWithLifecycle(viewLifecycleOwner.lifecycle, Lifecycle.State.STARTED)
			.map { session ->
				if (session == null) null
				else serverRepository.getServer(session.serverId)
			}
			.onEach { server ->
				notificationRepository.updateServerNotifications(server)
			}
			.launchIn(viewLifecycleOwner.lifecycleScope)
	}
}
