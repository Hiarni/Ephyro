package org.jellyfin.androidtv.util

import android.view.Gravity
import android.widget.PopupMenu
import androidx.fragment.app.FragmentActivity
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemActionHandler
import org.jellyfin.androidtv.ui.itemhandling.ItemKeyResult
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuEntry
import org.jellyfin.sdk.model.api.UserItemDataDto

/**
 * Entry point for PLAY, PLAY_PAUSE, MENU and Y on cards. The leanback screens get the menus as a popup at the focused
 * view; Compose screens use [onKey], [menuEntries] and [perform] and show the entries themselves.
 */
class KeyProcessor(
	private val actions: ItemActionHandler,
) {
	/** Handles [key] (on key up) for the selected card; false when the key was not consumed. */
	fun handleKey(key: Int, rowItem: BaseRowItem?, activity: FragmentActivity?): Boolean {
		if (rowItem == null || activity == null) return false

		return when (val result = actions.onKey(key, rowItem, activity)) {
			ItemKeyResult.Pass -> false
			is ItemKeyResult.Menu -> {
				showMenu(result.entries, rowItem, activity)
				true
			}

			ItemKeyResult.Consumed, is ItemKeyResult.Play, is ItemKeyResult.Slideshow -> true
		}
	}

	/** Shows the menu of [rowItem] (item menu, or queue menu for entries of the music queue) at the focused view. */
	fun createItemMenu(rowItem: BaseRowItem, userData: UserItemDataDto?, activity: FragmentActivity): PopupMenu =
		showMenu(actions.menu(rowItem, userData), rowItem, activity)

	/** Compose: the key rules without a popup; [ItemKeyResult.Menu] is for the caller to show at the card. */
	fun onKey(key: Int, rowItem: BaseRowItem, activity: FragmentActivity): ItemKeyResult = actions.onKey(key, rowItem, activity)

	/**
	 * Compose: whether the card keeps [key] (asked on key down, so down and up go to the same place); false lets it
	 * travel on, PLAY to the media session while music plays.
	 */
	fun takesKey(key: Int, rowItem: BaseRowItem): Boolean = actions.decide(key, rowItem) != ItemKeyResult.Pass

	/** Compose: the entries of the card's menu, as [createItemMenu] shows them. */
	fun menuEntries(rowItem: BaseRowItem): List<ItemMenuEntry> = actions.menu(rowItem)

	/** Compose: runs the entry the user picked. */
	fun perform(entry: ItemMenuEntry, rowItem: BaseRowItem, activity: FragmentActivity): Boolean =
		actions.perform(entry.action, rowItem, activity)

	private fun showMenu(entries: List<ItemMenuEntry>, rowItem: BaseRowItem, activity: FragmentActivity): PopupMenu {
		val anchor = activity.currentFocus ?: activity.window.decorView
		val menu = PopupMenu(activity, anchor, Gravity.END)
		entries.forEachIndexed { order, entry -> menu.menu.add(0, entry.action.id, order, entry.label) }
		menu.setOnMenuItemClickListener { menuItem ->
			val action = ItemMenuAction.fromId(menuItem.itemId)
			action != null && actions.perform(action, rowItem, activity)
		}
		menu.show()
		return menu
	}
}
