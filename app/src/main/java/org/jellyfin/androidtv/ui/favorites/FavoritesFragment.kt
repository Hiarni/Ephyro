package org.jellyfin.androidtv.ui.favorites

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.fragment.compose.content
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbar
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.jellyfin.androidtv.ui.tv.card.ProvideCardEnvironment
import org.jellyfin.androidtv.ui.tv.rows.CardGroupRowFactory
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
		val toolbarFocus = remember { FocusRequester() }
		val focusToolbar = remember { { runCatching { toolbarFocus.requestFocus() }.getOrDefault(false) } }

		Column {
			Box(modifier = Modifier.focusRequester(toolbarFocus)) {
				MainToolbar(MainToolbarActiveButton.Favorites)
			}

			Box(modifier = Modifier.fillMaxSize()) {
				ProvideCardEnvironment {
					TvRows(
						rows = state.rows.orEmpty(),
						state = rowsState,
						gap = gap.intValue,
						actions = actions,
						menus = menus,
						fallbackFocus = focusToolbar,
						modifier = Modifier.fillMaxSize(),
					)
				}
				if (state.rows?.isEmpty() == true) FavoritesMessage(state.unreachable, focusToolbar)
			}
		}
	}

	@Composable
	private fun FavoritesMessage(unreachable: Boolean, focusToolbar: () -> Boolean) {
		LaunchedEffect(Unit) { focusToolbar() }
		Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
			Text(
				text = stringResource(if (unreachable) R.string.server_connection_failed else R.string.favorites_empty),
				style = JellyfinTheme.typography.default,
				color = EphyroColors.TextSecondary,
				textAlign = TextAlign.Center,
				modifier = Modifier.padding(horizontal = 96.dp),
			)
		}
	}
}
