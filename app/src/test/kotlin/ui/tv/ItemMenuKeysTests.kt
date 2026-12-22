package org.jellyfin.androidtv.ui.tv

import android.view.KeyEvent
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.tv.menu.ItemMenuKey
import org.jellyfin.androidtv.ui.tv.menu.ItemMenuKeys

class ItemMenuKeysTests : FunSpec({
	val ok = KeyEvent.KEYCODE_DPAD_CENTER
	val down = KeyEvent.ACTION_DOWN
	val up = KeyEvent.ACTION_UP

	test("the rest of the long press that opened the menu picks nothing") {
		val keys = ItemMenuKeys()
		keys.filter(ok, down, 7) shouldBe ItemMenuKey.Drop
		keys.filter(ok, down, 8) shouldBe ItemMenuKey.Drop
		keys.filter(ok, up, 0) shouldBe ItemMenuKey.Drop
	}

	test("a press that starts in the menu reaches the entries, also when held") {
		val keys = ItemMenuKeys()
		keys.filter(ok, down, 0) shouldBe ItemMenuKey.Pass
		keys.filter(ok, down, 1) shouldBe ItemMenuKey.Pass
		keys.filter(ok, up, 0) shouldBe ItemMenuKey.Pass
		keys.filter(KeyEvent.KEYCODE_ENTER, down, 0) shouldBe ItemMenuKey.Pass
	}

	test("moving and back are left to the menu") {
		val keys = ItemMenuKeys()
		keys.filter(KeyEvent.KEYCODE_DPAD_DOWN, down, 0) shouldBe ItemMenuKey.Pass
		keys.filter(KeyEvent.KEYCODE_DPAD_UP, down, 3) shouldBe ItemMenuKey.Pass
		keys.filter(KeyEvent.KEYCODE_BACK, up, 0) shouldBe ItemMenuKey.Pass
	}

	test("a new press of MENU or Y closes the menu, the release of the opening one does not") {
		val keys = ItemMenuKeys()
		keys.filter(KeyEvent.KEYCODE_MENU, up, 0) shouldBe ItemMenuKey.Drop
		keys.filter(KeyEvent.KEYCODE_MENU, down, 0) shouldBe ItemMenuKey.Drop
		keys.filter(KeyEvent.KEYCODE_MENU, up, 0) shouldBe ItemMenuKey.Close
		keys.filter(KeyEvent.KEYCODE_BUTTON_Y, down, 0) shouldBe ItemMenuKey.Drop
		keys.filter(KeyEvent.KEYCODE_BUTTON_Y, up, 0) shouldBe ItemMenuKey.Close
	}
})
