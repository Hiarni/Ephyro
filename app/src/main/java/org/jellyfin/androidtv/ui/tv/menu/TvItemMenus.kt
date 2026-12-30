package org.jellyfin.androidtv.ui.tv.menu

import android.content.Context
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemKeyResult
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuEntry
import org.jellyfin.androidtv.util.KeyProcessor
import org.jellyfin.sdk.model.api.BaseItemDto

/** The card menu that is open: for which card, what it shows and where ([anchor] when it opened, [source] to follow). */
@Immutable
class OpenItemMenu(
	val rowItem: BaseRowItem,
	val header: ItemMenuHeader,
	val entries: List<ItemMenuEntry>,
	val anchor: TvMenuAnchor,
	val source: TvMenuAnchorSource,
	/** Asked first for the picked entry; false leaves it to the rules of the cards. */
	val onPick: (ItemMenuAction) -> Boolean = { false },
)

/** The choice of a playlist for [item], after its menu asked for it. */
@Immutable
class OpenPlaylistPicker(val item: BaseItemDto, val source: TvMenuAnchorSource)

/**
 * The card menus of one Compose screen: applies the key rules to MENU, Y, a long press of OK and PLAY on a card and
 * holds the one menu that is open, shown by [TvItemMenu]. One per screen, never one per card.
 */
@Stable
class TvItemMenus(
	private val keyProcessor: KeyProcessor,
	private val activity: ComponentActivity,
	private val header: (BaseRowItem) -> ItemMenuHeader = { rowItem -> defaultHeader(activity, rowItem) },
) {
	var open by mutableStateOf<OpenItemMenu?>(null)
		private set

	var picker by mutableStateOf<OpenPlaylistPicker?>(null)
		private set

	/** Outlives the menu and the screen. */
	val scope get() = activity.lifecycleScope

	/**
	 * A key that reached the screen itself; whether the screen has to drop it. From the moment a menu opens until its
	 * popup has the window focus (several frames on a slow TV), keys still go to the card, where OK would click it and
	 * the arrows would move the focus away from under the menu. BACK closes the menu, as it would in the popup.
	 */
	fun onScreenKey(keyCode: Int, action: Int): Boolean {
		if (open == null && picker == null) return false
		if (keyCode == KeyEvent.KEYCODE_BACK && action == KeyEvent.ACTION_UP) dismiss()
		return true
	}

	fun onMenu(rowItem: BaseRowItem?, anchor: TvMenuAnchorSource) = onMenu(rowItem, onOpen = null, anchor)

	/**
	 * MENU, Y or a long press of OK on the card of [rowItem]: its item menu, if it has one, beside the card [anchor]. With
	 * [onOpen] it also offers the page of the item, for cards that OK starts.
	 */
	fun onMenu(rowItem: BaseRowItem?, onOpen: (() -> Unit)?, anchor: TvMenuAnchorSource) {
		if (rowItem != null) handle(KeyEvent.KEYCODE_MENU, rowItem, anchor, onOpen)
	}

	/** PLAY released on the card of [rowItem]: plays it, or opens the play menu of a series, album or playlist. */
	fun onPlay(rowItem: BaseRowItem?, anchor: TvMenuAnchorSource) {
		if (rowItem != null) handle(KeyEvent.KEYCODE_MEDIA_PLAY, rowItem, anchor)
	}

	/** PLAY pressed on the card of [rowItem]: whether the card keeps it, or it goes on (to the media session). */
	fun takesPlay(rowItem: BaseRowItem?): Boolean =
		rowItem != null && keyProcessor.takesKey(KeyEvent.KEYCODE_MEDIA_PLAY, rowItem)

	/** Runs the picked entry; the menu closes first, so an entry that leaves the screen leaves no menu behind. */
	fun pick(entry: ItemMenuEntry) {
		val menu = open ?: return
		open = null
		val item = menu.rowItem.baseItem
		if (entry.action == ItemMenuAction.AddToPlaylist && item != null) choosePlaylist(item, menu.source)
		else if (!menu.onPick(entry.action)) keyProcessor.perform(entry, menu.rowItem, activity)
	}

	/** Asks for the playlist [item] goes on. The screen takes no keys until the lists are there. */
	fun choosePlaylist(item: BaseItemDto, source: TvMenuAnchorSource) {
		picker = OpenPlaylistPicker(item, source)
	}

	/** Opens a menu the screen puts together itself; what [onPick] does not take (false) does the same as on a card. */
	fun show(rowItem: BaseRowItem, entries: List<ItemMenuEntry>, source: TvMenuAnchorSource, onPick: (ItemMenuAction) -> Boolean) {
		val anchor = source.measure() ?: return
		open = OpenItemMenu(rowItem, header(rowItem), entries, anchor, source, onPick)
	}

	fun dismiss() {
		open = null
		picker = null
	}

	private fun handle(keyCode: Int, rowItem: BaseRowItem, source: TvMenuAnchorSource, onOpen: (() -> Unit)? = null) {
		val result = keyProcessor.onKey(keyCode, rowItem, activity)
		// Cards without a menu consume MENU all the same, so it reaches nothing else
		if (result !is ItemKeyResult.Menu || result.entries.isEmpty()) return
		val anchor = source.measure() ?: return
		open = if (onOpen == null) OpenItemMenu(rowItem, header(rowItem), result.entries, anchor, source) else OpenItemMenu(
			rowItem = rowItem,
			header = header(rowItem),
			entries = result.entries + ItemMenuEntry(ItemMenuAction.Open, R.string.lbl_details),
			anchor = anchor,
			source = source,
			onPick = { action -> (action == ItemMenuAction.Open).also { if (it) onOpen() } },
		)
	}

	private companion object {
		fun defaultHeader(context: Context, rowItem: BaseRowItem): ItemMenuHeader =
			ItemMenuHeaders.of(rowItem.baseItem, rowItem.getName(context).orEmpty(), context::runtimeText)
	}
}
