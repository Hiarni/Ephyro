package org.jellyfin.androidtv.ui.tv

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.floats.plusOrMinus
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.tv.menu.ItemMenuFollow
import org.jellyfin.androidtv.ui.tv.menu.ItemMenuPlacement
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchor

class ItemMenuPlacementTests : FunSpec({
	val window = IntSize(1920, 1080)
	val menu = IntSize(300, 400)
	val gap = 16
	val margin = 32

	fun card(left: Float, top: Float, width: Float = 200f, height: Float = 300f, zoom: Float = 1.2f) =
		TvMenuAnchor(left, top, left + width, top + height, zoom)

	fun place(anchor: TvMenuAnchor, size: IntSize = menu, space: IntSize = window) =
		ItemMenuPlacement.position(anchor, size, space, gap, margin)

	test("the menu sits right of the zoomed card, top aligned with it") {
		// Zoomed by 120 % around its centre: 180..420 wide, from 270 down
		place(card(200f, 300f)) shouldBe IntOffset(420 + gap, 270)
	}

	test("without room on the right it goes left of the zoomed card") {
		// Zoomed: 1580..1820, the menu would end at 2136
		place(card(1600f, 300f)) shouldBe IntOffset(1580 - gap - 300, 270)
	}

	test("the zoom counts: a card that fits unzoomed but not zoomed moves the menu to the left") {
		// Unzoomed the menu would end at 1300 + 200 + 16 + 300 = 1816 (fits), zoomed at 1300 + 220 + 16 + 300 = 1836
		val anchor = TvMenuAnchor(1300f, 300f, 1500f, 600f, 1.2f)
		place(anchor, space = IntSize(1830 + margin, 1080)) shouldBe IntOffset(1280 - gap - 300, 270)
	}

	test("near the bottom the menu moves up into the window") {
		place(card(200f, 900f)) shouldBe IntOffset(420 + gap, 1080 - margin - 400)
	}

	test("near the top it moves down to the margin") {
		place(card(200f, 0f)) shouldBe IntOffset(420 + gap, margin)
	}

	test("a menu taller than the window starts at the top margin") {
		place(card(200f, 300f), size = IntSize(300, 2000)) shouldBe IntOffset(420 + gap, margin)
	}

	test("with room on neither side the wider side wins and the menu stays inside") {
		val narrow = IntSize(700, 1080)
		// Card in the middle (zoom 1): 200 left of it, 200 right of it, the menu needs 316
		place(card(200f, 300f, width = 300f, zoom = 1f), space = narrow) shouldBe IntOffset(700 - margin - 300, 300)
		// More room on the left
		place(card(300f, 300f, width = 350f, zoom = 1f), space = narrow) shouldBe IntOffset(margin, 300)
	}

	test("the anchor of a card still zooming is taken back to its unzoomed bounds") {
		val anchor = TvMenuAnchor.fromVisible(190f, 285f, 410f, 615f, currentScale = 1.1f, zoom = 1.15f)
		anchor.left shouldBe (200f plusOrMinus 0.01f)
		anchor.top shouldBe (300f plusOrMinus 0.01f)
		anchor.right shouldBe (400f plusOrMinus 0.01f)
		anchor.bottom shouldBe (600f plusOrMinus 0.01f)
		anchor.zoom shouldBe 1.15f
	}

	test("an open menu follows its card while a list still scrolls it, then stops once it stood still") {
		val start = card(200f, 600f)
		val follow = ItemMenuFollow(start, stillFrames = 3, maxFrames = 100)
		// The column moves the row up below the header
		follow.onFrame(card(200f, 450f)) shouldBe true
		follow.anchor shouldBe card(200f, 450f)
		follow.onFrame(card(200f, 300f)) shouldBe true
		follow.anchor shouldBe card(200f, 300f)
		// Less than half a pixel is no move
		follow.onFrame(card(200.2f, 300f)) shouldBe true
		follow.onFrame(card(200f, 300.3f)) shouldBe true
		follow.onFrame(card(200f, 300f)) shouldBe false
		follow.anchor shouldBe card(200f, 300f)
	}

	test("following ends when the card is gone, keeping its last place, and after the most frames") {
		val follow = ItemMenuFollow(card(200f, 300f))
		follow.onFrame(card(250f, 300f)) shouldBe true
		follow.onFrame(null) shouldBe false
		follow.anchor shouldBe card(250f, 300f)

		val moving = ItemMenuFollow(card(0f, 300f), stillFrames = 3, maxFrames = 4)
		(1..3).forEach { step -> moving.onFrame(card(step * 10f, 300f)) shouldBe true }
		moving.onFrame(card(40f, 300f)) shouldBe false
		moving.anchor shouldBe card(40f, 300f)
	}
})
