package org.jellyfin.androidtv.ui.tv.rows

import android.content.Context
import androidx.lifecycle.LifecycleOwner
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.itemhandling.AudioQueue
import org.jellyfin.androidtv.ui.itemhandling.AudioQueueBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.GridButtonBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncher
import org.jellyfin.androidtv.ui.itemhandling.LaunchContext
import org.jellyfin.androidtv.ui.tv.menu.TvItemMenus
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.sdk.model.api.BaseItemDto

/** What every screen of rows does with its cards: OK opens or plays, MENU and holding OK open the menu, PLAY plays. */
class ItemRowActions(
	private val context: Context,
	private val rows: () -> List<TvColumnRow>,
	private val itemLauncher: ItemLauncher,
	private val menus: TvItemMenus,
	/** What has to be loaded for a click ends with this owner. */
	private val owner: () -> LifecycleOwner,
	private val focused: (rowKey: String, key: String?) -> Unit,
	/** A button of the screen was pressed; false leaves it to the launcher, which knows the live TV ones. */
	private val onButton: (GridButton) -> Boolean = { false },
	/** OK starts this item of the row instead of opening its page, which its menu offers then. */
	private val starts: (rowKey: String, item: BaseItemDto) -> Boolean = { _, _ -> false },
	private val start: (BaseItemDto) -> Unit = {},
) : TvRowActions {
	override fun onFocused(rowKey: String, key: String?) {
		focused(rowKey, key)
	}

	override fun onClick(rowKey: String, key: String, anchor: TvMenuAnchorSource) {
		val item = started(rowKey, item(rowKey, key))
		if (item != null) start(item) else open(rowKey, key)
	}

	private fun started(rowKey: String, item: BaseRowItem?): BaseItemDto? =
		item?.baseItem?.takeIf { it.canPlay() && starts(rowKey, it) }

	private fun open(rowKey: String, key: String) {
		val row = rows().firstOrNull { it.key == rowKey } as? ItemRow ?: return
		val index = row.entries.indexOfFirst { it.model.key == key }
		val item = row.entries.getOrNull(index)?.row ?: return
		if (item is GridButtonBaseRowItem && onButton(item.gridButton)) return
		// Music plays the row from the clicked track on, photos follow the query of the row
		val launchContext = LaunchContext(
			items = row.entries.map { it.row },
			index = index,
			queryType = row.queryType,
			audioQueue = (item as? AudioQueueBaseRowItem)?.let { AudioQueue(it.queueEntry, index) },
		)
		itemLauncher.launch(item, launchContext, context, owner())
	}

	override fun onMenu(rowKey: String, key: String, anchor: TvMenuAnchorSource) {
		val item = item(rowKey, key)
		menus.onMenu(item, onOpen = if (started(rowKey, item) == null) null else ({ open(rowKey, key) }), anchor)
	}

	override fun onPlay(rowKey: String, key: String, anchor: TvMenuAnchorSource) {
		menus.onPlay(item(rowKey, key), anchor)
	}

	override fun takesPlay(rowKey: String, key: String): Boolean = menus.takesPlay(item(rowKey, key))

	private fun item(rowKey: String, key: String) = rows().findEntry(rowKey, key)?.row
}
