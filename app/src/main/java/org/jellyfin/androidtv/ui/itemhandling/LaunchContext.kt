package org.jellyfin.androidtv.ui.itemhandling

import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder

/** The clicked card is entry [index] of the music queue (the now playing rows). */
data class AudioQueue(
	val entry: QueueEntry,
	val index: Int,
)

/**
 * Where a clicked card comes from. The launcher needs it for music (play the whole row from the clicked track) and
 * photos (the slideshow follows the order of the row or grid).
 */
data class LaunchContext(
	/** The cards of the row or grid the click came from. */
	val items: List<BaseRowItem> = emptyList(),
	/** Position of the clicked card in its row (with a leanback adapter its adapter position, as before), -1 if unknown. */
	val index: Int = -1,
	/** The query behind [items]; null for plain lists, where a photo click does nothing (as before). */
	val queryType: QueryType? = null,
	val sortBy: ItemSortBy? = null,
	val sortOrder: SortOrder? = null,
	/** Set when the card is an entry of the music queue. */
	val audioQueue: AudioQueue? = null,
) {
	companion object {
		/** The leanback way: the adapter of the clicked row stands for the context (until stage 7). */
		fun fromAdapter(rowItem: BaseRowItem, adapter: MutableObjectAdapter<Any>?): LaunchContext {
			val rowAdapter = adapter as? ItemRowAdapter
			return fromRow(
				rowItem = rowItem,
				rowItems = adapter?.toList().orEmpty(),
				queryType = rowAdapter?.queryType,
				sortBy = rowAdapter?.sortBy,
				sortOrder = rowAdapter?.sortOrder,
			)
		}

		internal fun fromRow(
			rowItem: BaseRowItem,
			rowItems: List<Any>,
			queryType: QueryType?,
			sortBy: ItemSortBy?,
			sortOrder: SortOrder?,
		): LaunchContext {
			// Position by equality like adapter.indexOf before: cards are equal when their item ids are
			val index = rowItems.indexOf(rowItem)
			return LaunchContext(
				items = rowItems.filterIsInstance<BaseRowItem>(),
				index = index,
				queryType = queryType,
				sortBy = sortBy,
				sortOrder = sortOrder,
				audioQueue = (rowItem as? AudioQueueBaseRowItem)?.let { AudioQueue(it.queueEntry, index) },
			)
		}
	}
}
