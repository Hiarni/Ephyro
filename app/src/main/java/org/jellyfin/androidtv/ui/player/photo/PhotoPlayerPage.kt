package org.jellyfin.androidtv.ui.player.photo

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.BaseScreen
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.page.Page
import org.jellyfin.androidtv.ui.navigation.page.PageHost
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.koin.core.component.inject
import java.util.UUID

/** The photo [itemId], its album sorted by [sortBy] in [sortOrder]. */
class PhotoPlayerPage(
	host: PageHost,
	private val itemId: UUID,
	private val sortBy: ItemSortBy,
	private val sortOrder: SortOrder,
	private val autoPlay: Boolean,
) : Page(host) {
	companion object {
		/**
		 * The sort fields of the album: [sortBy], then the name like the grids (field plus name), so photos with an equal
		 * value (same date, same rating) follow each other in the order the grid shows them.
		 */
		fun albumSortFields(sortBy: ItemSortBy): Set<ItemSortBy> = linkedSetOf(sortBy, ItemSortBy.SORT_NAME)
	}

	private val viewModel by viewModel<PhotoPlayerViewModel>()
	private val navigationRepository by inject<NavigationRepository>()

	override fun onCreate() {
		// Load requested item in viewmodel
		lifecycleScope.launch {
			if (!viewModel.loadItem(itemId, albumSortFields(sortBy), sortOrder)) {
				Toast.makeText(context, R.string.server_connection_failed, Toast.LENGTH_LONG).show()
				lifecycle.withResumed { navigationRepository.leave() }
				return@launch
			}

			if (autoPlay) viewModel.autoPlay()
		}
	}

	override fun onStart() = viewModel.setShown(true)
	override fun onStop() = viewModel.setShown(false)

	@Composable
	override fun Content() {
		BaseScreen {
			PhotoPlayerScreen()
		}
	}
}
