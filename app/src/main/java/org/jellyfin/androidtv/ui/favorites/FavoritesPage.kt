package org.jellyfin.androidtv.ui.favorites

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.navigation.page.PageHost
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbar
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.jellyfin.androidtv.ui.tv.card.CardSettings
import org.jellyfin.androidtv.ui.tv.card.ProvideCardEnvironment
import org.jellyfin.androidtv.ui.tv.rows.CardGroupRowFactory
import org.jellyfin.androidtv.ui.tv.rows.RowsMessage
import org.jellyfin.androidtv.ui.tv.rows.ToolbarFocus
import org.jellyfin.androidtv.ui.tv.rows.TvColumnRow
import org.jellyfin.androidtv.ui.tv.rows.TvRows
import org.jellyfin.androidtv.ui.tv.rows.TvRowsPage
import org.jellyfin.androidtv.ui.tv.rows.TvRowsState
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.core.component.inject
import java.util.UUID
import org.koin.core.parameter.parametersOf

/** All favourites, or the whole watchlist, in one place, reachable from the toolbar between "Home" and "Search". */
class FavoritesPage(host: PageHost, private val list: MarkedList) : TvRowsPage(host) {
	private val api by inject<ApiClient>()
	private val viewModel by viewModel<FavoritesViewModel> { parametersOf(list) }
	private val rowsState by lazy { TvRowsState(focusMemory.list, focusMemory.rows) }

	override val rows: List<TvColumnRow> get() = viewModel.state.value.rows.orEmpty()
	override val selector get() = viewModel.selector

	override fun createCards(settings: CardSettings) =
		viewModel.setFactory(CardGroupRowFactory(context, api, settings))

	override fun onItemChanged(id: UUID) = viewModel.onItemChanged(id)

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
		val state by viewModel.state.collectAsState()
		val toolbarFocus = remember { ToolbarFocus() }

		Column {
			Box(modifier = remember { toolbarFocus.modifier { rows.isEmpty() } }) {
				MainToolbar(when (list) {
					MarkedList.FAVORITES -> MainToolbarActiveButton.Favorites
					MarkedList.WATCHLIST -> MainToolbarActiveButton.Watchlist
				}, activeButtonFocus = toolbarFocus.activeButton)
			}

			Box(modifier = Modifier.fillMaxSize()) {
				ProvideCardEnvironment {
					TvRows(
						rows = state.rows.orEmpty(),
						state = rowsState,
						gap = gap.intValue,
						actions = actions,
						menus = menus,
						fallbackFocus = toolbarFocus::request,
						modifier = Modifier.fillMaxSize(),
						takeFocus = !toolbarFocus.used,
					)
				}
				if (state.rows?.isEmpty() == true) RowsMessage(
					text = stringResource(
						when {
							state.unreachable -> R.string.server_connection_failed
							list == MarkedList.WATCHLIST -> R.string.watchlist_empty
							else -> R.string.favorites_empty
						}
					),
					toolbar = toolbarFocus,
				)
			}
		}
	}
}
