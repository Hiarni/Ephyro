@file:OptIn(FlowPreview::class)

package org.jellyfin.androidtv.ui.home

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.fragment.compose.AndroidFragment
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.debounce
import org.jellyfin.androidtv.ui.tv.rows.SELECTION_SETTLE_MS

/** The leanback rows, which the developer switch "home off" still opens until stage 2 is measured. */
@Composable
fun LeanbackHome() {
	val rowsFocusRequester = remember { FocusRequester() }
	LaunchedEffect(rowsFocusRequester) { runCatching { rowsFocusRequester.requestFocus() } }
	var fragment by remember { mutableStateOf<HomeRowsFragment?>(null) }
	val items = remember(fragment) {
		(fragment?.selectedItem ?: MutableStateFlow(null)).debounce { if (it == null) 0L else SELECTION_SETTLE_MS }
	}
	HomeFrame(items = items, onReload = { fragment?.reloadRows() }) {
		HomeRowsHost(rowsFocusRequester) { fragment = it }
	}
}

@Composable
private fun HomeRowsHost(rowsFocusRequester: FocusRequester, onFragment: (HomeRowsFragment) -> Unit) {
	var rowsSupportFragment by remember { mutableStateOf<HomeRowsFragment?>(null) }
	run {
		// The leanback code has its own awful focus handling that doesn't work properly with Compose view inteop to workaround this
		// issue we add custom behavior that only allows focus exit when the current selected row is the first one. Additionally when
		// we do switch the focus, we reset the leanback state so it won't cause weird behavior when focus is regained
		AndroidFragment<HomeRowsFragment>(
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
				.fillMaxSize(),
			maxLifecycle = Lifecycle.State.RESUMED,
			onUpdate = { fragment ->
				rowsSupportFragment = fragment
				onFragment(fragment)
			}
		)
	}
}
