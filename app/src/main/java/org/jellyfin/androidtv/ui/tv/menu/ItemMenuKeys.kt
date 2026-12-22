package org.jellyfin.androidtv.ui.tv.menu

import android.view.KeyEvent

/** What the open card menu does with a key before its entries see it. */
enum class ItemMenuKey {
	/** The entries handle it (move, pick). */
	Pass,

	/** Swallowed: the rest of a press that began before the menu opened. */
	Drop,

	/** Closes the menu, as MENU did on the leanback popup. */
	Close,
}

/**
 * Key filter of the open card menu. Holding OK on a card opens the menu while the key is still down: its repeats and
 * its release must not pick the first entry, only a press that starts in the menu does. MENU or Y close it again.
 */
class ItemMenuKeys {
	private var confirmPressed = false
	private var menuPressed = false

	fun filter(keyCode: Int, action: Int, repeatCount: Int): ItemMenuKey = when (keyCode) {
		KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_SPACE -> when (action) {
			KeyEvent.ACTION_DOWN -> {
				if (repeatCount == 0) confirmPressed = true
				if (confirmPressed) ItemMenuKey.Pass else ItemMenuKey.Drop
			}

			KeyEvent.ACTION_UP -> {
				val pressed = confirmPressed
				confirmPressed = false
				if (pressed) ItemMenuKey.Pass else ItemMenuKey.Drop
			}

			else -> ItemMenuKey.Pass
		}

		// The release of the MENU that opened the menu went to the card: only a new press closes it
		KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BUTTON_Y -> when (action) {
			KeyEvent.ACTION_DOWN -> {
				if (repeatCount == 0) menuPressed = true
				ItemMenuKey.Drop
			}

			KeyEvent.ACTION_UP -> {
				val pressed = menuPressed
				menuPressed = false
				if (pressed) ItemMenuKey.Close else ItemMenuKey.Drop
			}

			else -> ItemMenuKey.Drop
		}

		else -> ItemMenuKey.Pass
	}
}
