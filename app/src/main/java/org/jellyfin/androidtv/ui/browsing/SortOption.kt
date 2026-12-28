package org.jellyfin.androidtv.ui.browsing

import androidx.annotation.StringRes
import org.jellyfin.androidtv.R
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder

/**
 * One entry of the library sort menu: its name, the sort field and the direction, at first the one that goes with it. The
 * grid sorts by name second.
 */
data class SortOption(
	@JvmField @StringRes val nameRes: Int,
	@JvmField val value: ItemSortBy,
	@JvmField val order: SortOrder,
) {
	/** The same field the other way round. */
	fun reversed(): SortOption =
		copy(order = if (order == SortOrder.DESCENDING) SortOrder.ASCENDING else SortOrder.DESCENDING)

	/** What comes first and last, "A → Z". */
	val directionRes: Int
		@StringRes get() {
			val descending = order == SortOrder.DESCENDING
			return when (value) {
				ItemSortBy.SORT_NAME -> if (descending) R.string.sort_name_descending else R.string.sort_name_ascending
				ItemSortBy.RUNTIME -> if (descending) R.string.sort_length_descending else R.string.sort_length_ascending
				ItemSortBy.COMMUNITY_RATING, ItemSortBy.CRITIC_RATING ->
					if (descending) R.string.sort_rating_descending else R.string.sort_rating_ascending

				ItemSortBy.OFFICIAL_RATING -> if (descending) R.string.sort_age_descending else R.string.sort_age_ascending
				else -> if (descending) R.string.sort_date_descending else R.string.sort_date_ascending
			}
		}

	companion object {
		/** The sort options of a library in menu order; the index is the menu item id. */
		@JvmStatic
		fun forCollectionType(collectionType: CollectionType?): List<SortOption> = buildList {
			val tvShows = collectionType == CollectionType.TVSHOWS
			add(SortOption(R.string.lbl_name, ItemSortBy.SORT_NAME, SortOrder.ASCENDING))
			val dateAdded = if (tvShows) R.string.lbl_date_show_added else R.string.lbl_date_added
			add(SortOption(dateAdded, ItemSortBy.DATE_CREATED, SortOrder.DESCENDING))
			add(SortOption(R.string.lbl_premier_date, ItemSortBy.PREMIERE_DATE, SortOrder.DESCENDING))
			add(SortOption(R.string.lbl_rating, ItemSortBy.OFFICIAL_RATING, SortOrder.ASCENDING))
			add(SortOption(R.string.lbl_community_rating, ItemSortBy.COMMUNITY_RATING, SortOrder.DESCENDING))
			add(SortOption(R.string.lbl_critic_rating, ItemSortBy.CRITIC_RATING, SortOrder.DESCENDING))
			if (tvShows) {
				add(SortOption(R.string.lbl_last_played, ItemSortBy.SERIES_DATE_PLAYED, SortOrder.DESCENDING))
				add(SortOption(R.string.lbl_date_episode_added, ItemSortBy.DATE_LAST_CONTENT_ADDED, SortOrder.DESCENDING))
			} else {
				add(SortOption(R.string.lbl_last_played, ItemSortBy.DATE_PLAYED, SortOrder.DESCENDING))
				if (collectionType == CollectionType.MOVIES) add(SortOption(R.string.lbl_runtime, ItemSortBy.RUNTIME, SortOrder.ASCENDING))
			}
		}
	}
}
