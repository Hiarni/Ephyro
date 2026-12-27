package org.jellyfin.androidtv.ui.home

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.data.repository.NotificationsRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.itemhandling.GridButtonBaseRowItem
import org.jellyfin.androidtv.ui.navigation.page.PageHost
import org.jellyfin.androidtv.ui.tv.card.CardSettings
import org.jellyfin.androidtv.ui.tv.card.ProvideCardEnvironment
import org.jellyfin.androidtv.ui.tv.home.CardHomeRowFactory
import org.jellyfin.androidtv.ui.tv.home.HomeNotificationCards
import org.jellyfin.androidtv.ui.tv.home.HomeNotificationsRow
import org.jellyfin.androidtv.ui.tv.home.HomeViewModel
import org.jellyfin.androidtv.ui.tv.rows.RowSelection
import org.jellyfin.androidtv.ui.tv.rows.RowsMessage
import org.jellyfin.androidtv.ui.tv.rows.ToolbarFocus
import org.jellyfin.androidtv.ui.tv.rows.TvColumnRow
import org.jellyfin.androidtv.ui.tv.rows.TvRows
import org.jellyfin.androidtv.ui.tv.rows.TvRowsPage
import org.jellyfin.androidtv.ui.tv.rows.TvRowsState
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.core.component.inject
import java.util.UUID

/** The home screen: toolbar, header of the selected item and the rows of [HomeViewModel]. */
class HomePage(host: PageHost) : TvRowsPage(host) {
	private val api by inject<ApiClient>()
	private val sessionRepository by inject<SessionRepository>()
	private val serverRepository by inject<ServerRepository>()
	private val notificationRepository by inject<NotificationsRepository>()
	private val viewModel by viewModel<HomeViewModel>()
	private val rowsState by lazy { TvRowsState(focusMemory.list, focusMemory.rows) }

	override val rows: List<TvColumnRow> get() = viewModel.column.value
	override val selector get() = viewModel.selector

	override fun createCards(settings: CardSettings) =
		viewModel.setFactory(CardHomeRowFactory(context, api, settings))

	override fun onItemChanged(id: UUID) = viewModel.onItemChanged(id)
	override fun onSettingsClosed() = viewModel.refreshSettings()

	override fun startsOnClick(rowKey: String, item: BaseItemDto) =
		// A row placed twice has a number behind its key
		rowKey.substringBefore('#') == HomeSectionType.RESUME.serializedName && userPreferences[UserPreferences.homeResumeStarts]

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
		viewModel.onResumed()
	}

	override fun onPause() {
		super.onPause()
		viewModel.onPaused()
	}

	@Composable
	override fun Content() {
		val toolbarFocus = remember { ToolbarFocus() }
		val items = remember { viewModel.selector.selection.map { selection -> selection?.entry?.row?.takeUnless { it is GridButtonBaseRowItem } } }

		HomeFrame(items = items, onReload = viewModel::reload, toolbarFocus = toolbarFocus, waiting = { rows.isEmpty() }) {
			val rows by viewModel.column.collectAsState()
			val status by viewModel.status.collectAsState()

			Box(modifier = Modifier.fillMaxSize()) {
				ProvideCardEnvironment {
					TvRows(
						rows = rows,
						state = rowsState,
						gap = gap.intValue,
						actions = actions,
						menus = menus,
						fallbackFocus = toolbarFocus::request,
						modifier = Modifier.fillMaxSize(),
						takeFocus = !toolbarFocus.used,
					) { row ->
						if (row is HomeNotificationsRow) HomeNotificationCards(
							row = row,
							onFocused = { rowKey -> actions.onFocused(rowKey, null) },
							onClick = { card -> notificationRepository.dismissNotification(card.notification) },
						)
					}
				}
				if (rows.isEmpty()) RowsMessage(status, toolbarFocus)
			}
		}
	}

	override fun onCreate() {
		super.onCreate()

		sessionRepository.currentSession
			.flowWithLifecycle(shown.lifecycle, Lifecycle.State.STARTED)
			.map { session ->
				if (session == null) null
				else serverRepository.getServer(session.serverId)
			}
			.onEach { server ->
				notificationRepository.updateServerNotifications(server)
			}
			.launchIn(shown.lifecycleScope)
	}
}
