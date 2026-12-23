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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.fragment.compose.content
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.data.repository.NotificationsRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.itemhandling.GridButtonBaseRowItem
import org.jellyfin.androidtv.ui.tv.card.ProvideCardEnvironment
import org.jellyfin.androidtv.ui.tv.home.CardHomeRowFactory
import org.jellyfin.androidtv.ui.tv.home.HomeNotificationCards
import org.jellyfin.androidtv.ui.tv.home.HomeNotificationsRow
import org.jellyfin.androidtv.ui.tv.home.HomeStatus
import org.jellyfin.androidtv.ui.tv.home.HomeViewModel
import org.jellyfin.androidtv.ui.tv.rows.RowSelection
import org.jellyfin.androidtv.ui.tv.rows.TvColumnRow
import org.jellyfin.androidtv.ui.tv.rows.TvRows
import org.jellyfin.androidtv.ui.tv.rows.TvRowsFragment
import org.jellyfin.androidtv.ui.tv.rows.TvRowsState
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import java.util.UUID

/** The home screen: toolbar, header of the selected item and the rows of [HomeViewModel]. */
class HomeFragment : TvRowsFragment() {
	private val api by inject<ApiClient>()
	private val sessionRepository by inject<SessionRepository>()
	private val serverRepository by inject<ServerRepository>()
	private val notificationRepository by inject<NotificationsRepository>()
	private val viewModel by viewModel<HomeViewModel>()
	private val rowsState by lazy { TvRowsState(focusMemory.list, focusMemory.rows) }

	// Developer switch "home off": the leanback rows
	override val active by lazy { userPreferences[UserPreferences.composeHomeEnabled] }
	override val rows: List<TvColumnRow> get() = viewModel.column.value
	override val selector get() = viewModel.selector

	override fun createCards(density: Density, lightMode: Boolean) =
		viewModel.setFactory(CardHomeRowFactory(requireContext(), api, density, lightMode))

	override fun onItemChanged(id: UUID) = viewModel.onItemChanged(id)
	override fun onSettingsClosed() = viewModel.refreshSettings()

	override fun showBackdrop(selection: RowSelection) {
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
		if (active) viewModel.onResumed()
	}

	override fun onPause() {
		super.onPause()
		if (active) viewModel.onPaused()
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	) = content {
		if (active) Home() else LeanbackHome()
	}

	@Composable
	private fun Home() {
		val toolbarFocus = remember { FocusRequester() }
		val items = remember { viewModel.selector.selection.map { selection -> selection?.entry?.row?.takeUnless { it is GridButtonBaseRowItem } } }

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
