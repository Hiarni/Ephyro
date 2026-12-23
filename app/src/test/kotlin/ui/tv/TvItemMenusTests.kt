package org.jellyfin.androidtv.ui.tv

import android.view.KeyEvent
import androidx.fragment.app.FragmentActivity
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.itemhandling.ItemKeyResult
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuEntry
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems
import org.jellyfin.androidtv.ui.tv.menu.ItemMenuHeader
import org.jellyfin.androidtv.ui.tv.menu.TvItemMenus
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchor
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import org.jellyfin.androidtv.util.KeyProcessor
import org.jellyfin.sdk.model.api.BaseItemKind

class TvItemMenusTests : FunSpec({
	val anchor = TvMenuAnchor(100f, 200f, 300f, 500f, 1.15f)
	val card = TvMenuAnchorSource { anchor }
	val header = ItemMenuHeader("Film", "1999")
	val entries = listOf(
		ItemMenuEntry(ItemMenuAction.Play, R.string.lbl_play),
		ItemMenuEntry(ItemMenuAction.MarkPlayed, R.string.lbl_mark_played),
	)

	fun menus(keys: KeyProcessor, activity: FragmentActivity = mockk()) = TvItemMenus(keys, activity, header = { header })

	test("MENU on a card with a menu opens it with its entries, its header and the card's place") {
		val row = ItemTestItems.row(ItemTestItems.item(BaseItemKind.MOVIE))
		val keys = mockk<KeyProcessor>()
		every { keys.onKey(KeyEvent.KEYCODE_MENU, row, any()) } returns ItemKeyResult.Menu(entries)
		val menus = menus(keys)

		menus.onMenu(row, card)

		val open = menus.open.shouldNotBeNull()
		open.rowItem shouldBeSameInstanceAs row
		open.entries shouldBe entries
		open.header shouldBe header
		open.anchor shouldBe anchor
		open.source shouldBeSameInstanceAs card
	}

	test("a card that is gone by the time its menu would open opens nothing, PLAY on it still played") {
		val row = ItemTestItems.row(ItemTestItems.item(BaseItemKind.MOVIE))
		val keys = mockk<KeyProcessor>()
		every { keys.onKey(any(), row, any()) } returns ItemKeyResult.Menu(entries)
		val menus = menus(keys)

		menus.onMenu(row) { null }
		menus.open.shouldBeNull()

		every { keys.onKey(KeyEvent.KEYCODE_MEDIA_PLAY, row, any()) } returns ItemKeyResult.Play(row.baseItem!!.id)
		menus.onPlay(row) { null }
		verify(exactly = 1) { keys.onKey(KeyEvent.KEYCODE_MEDIA_PLAY, row, any()) }
	}

	test("a card without a menu, an empty menu or no card opens nothing") {
		val row = ItemTestItems.row(ItemTestItems.item(BaseItemKind.PERSON))
		val keys = mockk<KeyProcessor>()
		every { keys.onKey(KeyEvent.KEYCODE_MENU, row, any()) } returns ItemKeyResult.Consumed
		val menus = menus(keys)

		menus.onMenu(row, card)
		menus.open.shouldBeNull()

		every { keys.onKey(KeyEvent.KEYCODE_MENU, row, any()) } returns ItemKeyResult.Menu(emptyList())
		menus.onMenu(row, card)
		menus.open.shouldBeNull()

		menus.onMenu(null, card)
		menus.open.shouldBeNull()
	}

	test("PLAY on a series opens its play menu, on a film it only plays") {
		val series = ItemTestItems.row(ItemTestItems.folder(BaseItemKind.SERIES))
		val film = ItemTestItems.row(ItemTestItems.item(BaseItemKind.MOVIE))
		val keys = mockk<KeyProcessor>()
		every { keys.onKey(KeyEvent.KEYCODE_MEDIA_PLAY, series, any()) } returns ItemKeyResult.Menu(entries)
		every { keys.onKey(KeyEvent.KEYCODE_MEDIA_PLAY, film, any()) } returns ItemKeyResult.Play(film.baseItem!!.id)
		val menus = menus(keys)

		menus.onPlay(film, card)
		menus.open.shouldBeNull()

		menus.onPlay(series, card)
		menus.open.shouldNotBeNull().rowItem shouldBeSameInstanceAs series
	}

	test("whether the card keeps PLAY follows the key rules, without a card it never does") {
		val row = ItemTestItems.row(ItemTestItems.item(BaseItemKind.MOVIE))
		val keys = mockk<KeyProcessor>()
		every { keys.takesKey(KeyEvent.KEYCODE_MEDIA_PLAY, row) } returnsMany listOf(true, false)
		val menus = menus(keys)

		menus.takesPlay(row) shouldBe true
		// Music is playing now: the key goes to the media session
		menus.takesPlay(row) shouldBe false
		menus.takesPlay(null) shouldBe false
	}

	test("picking an entry closes the menu before the entry runs") {
		val row = ItemTestItems.row(ItemTestItems.item(BaseItemKind.MOVIE))
		val activity = mockk<FragmentActivity>()
		val keys = mockk<KeyProcessor>()
		val menus = menus(keys, activity)
		every { keys.onKey(KeyEvent.KEYCODE_MENU, row, activity) } returns ItemKeyResult.Menu(entries)
		var openWhileRunning: Any? = Unit
		every { keys.perform(entries[1], row, activity) } answers {
			openWhileRunning = menus.open
			true
		}

		menus.onMenu(row, card)
		menus.pick(entries[1])

		verify(exactly = 1) { keys.perform(entries[1], row, activity) }
		openWhileRunning.shouldBeNull()
		menus.open.shouldBeNull()
		// Nothing open, nothing to run
		menus.pick(entries[0])
		verify(exactly = 0) { keys.perform(entries[0], any(), any()) }
	}

	test("dismissing closes without running anything") {
		val row = ItemTestItems.row(ItemTestItems.item(BaseItemKind.MOVIE))
		val keys = mockk<KeyProcessor>()
		every { keys.onKey(KeyEvent.KEYCODE_MENU, row, any()) } returns ItemKeyResult.Menu(entries)
		val menus = menus(keys)

		menus.onMenu(row, card)
		menus.dismiss()

		menus.open.shouldBeNull()
		verify(exactly = 0) { keys.perform(any(), any(), any()) }
	}

	test("while a menu is open the screen drops its keys until the popup has them, BACK closes the menu") {
		val row = ItemTestItems.row(ItemTestItems.item(BaseItemKind.MOVIE))
		val keys = mockk<KeyProcessor>()
		every { keys.onKey(KeyEvent.KEYCODE_MENU, row, any()) } returns ItemKeyResult.Menu(entries)
		val menus = menus(keys)

		// Nothing open: the screen handles its keys
		menus.onScreenKey(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN) shouldBe false

		menus.onMenu(row, card)
		// OK would click the card, an arrow move the focus from under the menu
		menus.onScreenKey(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.ACTION_DOWN) shouldBe true
		menus.onScreenKey(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.ACTION_DOWN) shouldBe true
		menus.onScreenKey(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN) shouldBe true
		menus.open.shouldNotBeNull()

		menus.onScreenKey(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_UP) shouldBe true
		menus.open.shouldBeNull()
		menus.onScreenKey(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.ACTION_DOWN) shouldBe false
	}

	test("a menu of the screen itself asks the screen first, then does the same as on a card") {
		val row = ItemTestItems.row(ItemTestItems.item(BaseItemKind.AUDIO))
		val keys = mockk<KeyProcessor>()
		every { keys.perform(any(), row, any()) } returns true
		val menus = menus(keys)
		val asked = mutableListOf<ItemMenuAction>()

		entries.take(2).forEachIndexed { index, entry ->
			menus.show(row, entries, card) { action ->
				asked += action
				index == 0
			}
			menus.pick(entry)
			menus.open.shouldBeNull()
		}

		asked shouldBe entries.take(2).map { it.action }
		verify(exactly = 1) { keys.perform(any(), row, any()) }
	}
})
