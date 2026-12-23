package org.jellyfin.androidtv.ui.player.photo

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.base.BaseScreen
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

class PhotoPlayerFragment : Fragment() {
	companion object {
		const val ARGUMENT_ITEM_ID = "item_id"
		const val ARGUMENT_ALBUM_SORT_BY = "album_sort_by"
		const val ARGUMENT_ALBUM_SORT_ORDER = "album_sort_order"
		const val ARGUMENT_AUTO_PLAY = "auto_play"

		/**
		 * The sort fields of the album: [sortBy], then the name like the grids (field plus name), so photos with an equal
		 * value (same date, same rating) follow each other in the order the grid shows them.
		 */
		fun albumSortFields(sortBy: ItemSortBy): Set<ItemSortBy> = linkedSetOf(sortBy, ItemSortBy.SORT_NAME)
	}

	private val viewModel by viewModel<PhotoPlayerViewModel>()
	private val navigationRepository by inject<NavigationRepository>()

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)

		// Load requested item in viewmodel
		lifecycleScope.launch {
			val itemId = requireNotNull(arguments?.getString(ARGUMENT_ITEM_ID)?.toUUIDOrNull())
			val albumSortBy = arguments?.getString(ARGUMENT_ALBUM_SORT_BY)?.let {
				ItemSortBy.Companion.fromNameOrNull(it)
			} ?: ItemSortBy.SORT_NAME
			val albumSortOrder = arguments?.getString(ARGUMENT_ALBUM_SORT_ORDER)?.let {
				SortOrder.Companion.fromNameOrNull(it)
			} ?: SortOrder.ASCENDING
			if (!viewModel.loadItem(itemId, albumSortFields(albumSortBy), albumSortOrder)) {
				Toast.makeText(requireContext(), R.string.server_connection_failed, Toast.LENGTH_LONG).show()
				lifecycle.withResumed { if (navigationRepository.canGoBack) navigationRepository.goBack() }
				return@launch
			}

			val autoPlay = arguments?.getBoolean(ARGUMENT_AUTO_PLAY) == true
			if (autoPlay) viewModel.autoPlay()
		}
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	) = content {
		BaseScreen {
			PhotoPlayerScreen()
		}
	}
}
