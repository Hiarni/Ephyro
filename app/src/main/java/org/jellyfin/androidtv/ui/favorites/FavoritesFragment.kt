package org.jellyfin.androidtv.ui.favorites

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.AndroidFragment
import androidx.fragment.compose.content
import androidx.leanback.app.RowsSupportFragment
import androidx.lifecycle.Lifecycle
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.search.SearchFragmentDelegate
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbar
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf

/** All favourites in one place, reachable from the toolbar between "Home" and "Search". */
class FavoritesFragment : Fragment() {
	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	) = content {
		val viewModel = koinViewModel<FavoritesViewModel>()
		val rowsDelegate = koinInject<SearchFragmentDelegate> { parametersOf(requireContext()) }
		val favorites by viewModel.favorites.collectAsState()
		val rowsFocusRequester = remember { FocusRequester() }

		// Reload on every visit: a heart set on a detail page should show up when coming back
		LaunchedEffect(Unit) { viewModel.load() }
		LaunchedEffect(favorites) {
			val groups = favorites ?: return@LaunchedEffect
			rowsDelegate.showResults(groups)
			if (groups.isNotEmpty()) rowsFocusRequester.requestFocus()
		}

		Column {
			MainToolbar(MainToolbarActiveButton.Favorites)

			if (favorites?.isEmpty() == true) {
				Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
					Text(
						text = stringResource(R.string.favorites_empty),
						style = JellyfinTheme.typography.default,
						color = EphyroColors.TextSecondary,
						textAlign = TextAlign.Center,
						modifier = Modifier.padding(horizontal = 96.dp),
					)
				}
			} else {
				var rowsSupportFragment by remember { mutableStateOf<RowsSupportFragment?>(null) }

				AndroidFragment<RowsSupportFragment>(
					modifier = Modifier
						.focusGroup()
						.focusRequester(rowsFocusRequester)
						.focusProperties {
							onExit = {
								val isFirstRowSelected = rowsSupportFragment?.selectedPosition?.let { it <= 0 } ?: false
								if (requestedFocusDirection != FocusDirection.Up || !isFirstRowSelected) {
									cancelFocusChange()
								} else {
									rowsSupportFragment?.selectedPosition = 0
									rowsSupportFragment?.verticalGridView?.clearFocus()
								}
							}
						}
						.padding(top = 5.dp)
						.fillMaxSize(),
					maxLifecycle = Lifecycle.State.RESUMED,
					onUpdate = { fragment ->
						rowsSupportFragment = fragment
						fragment.adapter = rowsDelegate.rowsAdapter
						fragment.onItemViewClickedListener = rowsDelegate.onItemViewClickedListener
						fragment.onItemViewSelectedListener = rowsDelegate.onItemViewSelectedListener
					}
				)
			}
		}
	}
}
