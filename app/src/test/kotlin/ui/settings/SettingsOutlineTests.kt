package org.jellyfin.androidtv.ui.settings.composable

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.settings.composable.SettingsOutline.Hidden
import org.jellyfin.androidtv.ui.settings.composable.SettingsOutline.Position
import org.jellyfin.androidtv.ui.settings.composable.SettingsOutline.Title

class SettingsOutlineTests : FunSpec({
	fun outline(content: SettingsListScope.() -> Unit) = SettingsListScope().apply(content).outline

	// 0 update, 1 heading, 2 + 3 entries, 4 heading, 5 note, 6 - 8 entries
	val page = outline {
		item { }
		group(11)
		item { }
		item { }
		group("Server")
		note { }
		items(listOf("a", "b", "c")) { }
	}

	test("Only entries count, headings and notes do not") {
		page.entries shouldBe 6
		page.groups shouldContainExactly listOf(1, 2, 3)
	}

	test("The position is counted through all groups and names the group") {
		page.position(0) shouldBe Position(1, 0, null)
		page.position(3) shouldBe Position(3, 1, Title(res = 11))
		page.position(8) shouldBe Position(6, 2, Title(name = "Server"))
	}

	test("Headings, notes and what is not there have no position") {
		listOf(-1, 1, 4, 5, 9).forEach { page.position(it) shouldBe null }
	}

	test("Hidden entries are counted beyond both ends of the visible part") {
		page.hidden(0, 8) shouldBe Hidden(0, 0)
		page.hidden(2, 6) shouldBe Hidden(1, 2)
		// Only a heading and a note are above: nothing more to choose there
		page.hidden(1, 3) shouldBe Hidden(1, 3)
	}

	test("A page that starts with a heading has no empty group in front") {
		val started = outline {
			group(1)
			item { }
			group(2)
			group(3)
			items(listOf(1, 2)) { }
		}
		started.groups shouldContainExactly listOf(1, 2)
		started.position(1) shouldBe Position(1, 0, Title(res = 1))
		started.position(4) shouldBe Position(2, 1, Title(res = 3))
	}

	test("The gauge has a part per group, as long as its entries, and fills the whole length") {
		val parts = page.segments(length = 64f, gap = 2f)
		parts.map { it.start to it.endInclusive } shouldContainExactly listOf(0f to 10f, 12f to 32f, 34f to 64f)
	}

	test("The dot is in the part of its group and moves down with every entry") {
		val parts = page.segments(length = 64f, gap = 2f)
		val points = (0..8).mapNotNull { page.position(it) }.map { it to page.point(it, length = 64f, gap = 2f) }
		points.forEach { (position, point) -> (point in parts[position.group]) shouldBe true }
		points.map { it.second } shouldContainExactly listOf(5f, 17f, 27f, 39f, 49f, 59f)
	}

	test("An empty page and one with more groups than room do not break the gauge") {
		outline { }.segments(100f, 2f).shouldBeEmpty()
		outline { repeat(5) { group(it + 1); item { } } }.segments(4f, 2f).size shouldBe 5
	}
})
