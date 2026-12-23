package org.jellyfin.androidtv.util

import androidx.activity.ComponentActivity
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemActionHandler
import org.jellyfin.androidtv.ui.itemhandling.ItemKeyResult
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuEntry

/** Entry point for PLAY, PLAY_PAUSE, MENU and Y on cards. The screens show the menus themselves. */
class KeyProcessor(
	private val actions: ItemActionHandler,
) {
	/** Applies the key rules; [ItemKeyResult.Menu] is for the caller to show at the card. */
	fun onKey(key: Int, rowItem: BaseRowItem, activity: ComponentActivity): ItemKeyResult = actions.onKey(key, rowItem, activity)

	/**
	 * Whether the card keeps [key] (asked on key down, so down and up go to the same place); false lets it
	 * travel on, PLAY to the media session while music plays.
	 */
	fun takesKey(key: Int, rowItem: BaseRowItem): Boolean = actions.decide(key, rowItem) != ItemKeyResult.Pass

	/** The entries of the card's menu. */
	fun menuEntries(rowItem: BaseRowItem): List<ItemMenuEntry> = actions.menu(rowItem)

	/** Runs the entry the user picked. */
	fun perform(entry: ItemMenuEntry, rowItem: BaseRowItem, activity: ComponentActivity): Boolean =
		actions.perform(entry.action, rowItem, activity)
}
