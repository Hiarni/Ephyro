package org.jellyfin.androidtv.ui.favorites

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.fragment.compose.content
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbar
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.jellyfin.androidtv.ui.tv.card.ProvideCardEnvironment
import org.jellyfin.androidtv.ui.tv.rows.CardGroupRowFactory
import org.jellyfin.androidtv.ui.tv.rows.RowsMessage
import org.jellyfin.androidtv.ui.tv.rows.ToolbarFocus
import org.jellyfin.androidtv.ui.tv.rows.TvColumnRow
import org.jellyfin.androidtv.ui.tv.rows.TvRows
import org.jellyfin.androidtv.ui.tv.rows.TvRowsFragment
import org.jellyfin.androidtv.ui.tv.rows.TvRowsState
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import java.util.UUID

/** All favourites in one place, reachable from the toolbar between "Home" and "Search". */
class FavoritesFragment : TvRowsFragment() {
	private val api by inject<ApiClient>()
	private val viewModel by viewModel<FavoritesViewModel>()
	private val rowsState by lazy { TvRowsState(focusMemory.list, focusMemory.rows) }

	override val rows: List<TvColumnRow> get() = viewModel.state.value.rows.orEmpty()
	override val selector get() = viewModel.selector

	override fun createCards(density: Density, lightMode: Boolean) =
		viewModel.setFactory(CardGroupRowFactory(requireContext(), api, density, lightMode))

	override fun onItemChanged(id: UUID) = viewModel.onItemChanged(id)

	override fun onResume() {
		super.onResume()
		viewModel.onResumed()
	}

	override fun onPause() {
		super.onPause()
		viewModel.onPaused()
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	) = content {
		val state by viewModel.state.collectAsState()
		val toolbarFocus = remember { ToolbarFocus() }

		Column {
			Box(modifier = remember { toolbarFocus.modifier { rows.isEmpty() } }) {
				MainToolbar(MainToolbarActiveButton.Favorites, activeButtonFocus = toolbarFocus.activeButton)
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
					text = stringResource(if (state.unreachable) R.string.server_connection_failed else R.string.favorites_empty),
					toolbar = toolbarFocus,
				)
			}
		}
	}
}
