package org.jellyfin.androidtv.ui.itemhandling

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.queueRow
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.row
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.track

class LaunchContextTests : FunSpec({
	test("a plain row gives its cards and the position, but no query") {
		val first = row(track())
		val second = row(track())
		val button = GridButton(1, "x")

		LaunchContext.fromRow(second, listOf(button, first, second)) shouldBe LaunchContext(items = listOf(first, second), index = 2)
	}

	test("without a row there is nothing to play from") {
		LaunchContext.fromRow(row(track()), emptyList()) shouldBe LaunchContext()
	}

	test("an entry of the music queue becomes the queue source") {
		val current = queueRow()
		val next = queueRow()
		val context = LaunchContext.fromRow(next, listOf(current, next))

		context.audioQueue shouldBe AudioQueue(next.queueEntry, 1)
		context.index shouldBe 1
	}

	test("the position is found by item id") {
		val song = track()
		val clicked = row(song)
		val context = LaunchContext.fromRow(clicked, listOf(row(track()), row(song), clicked))
		context.index shouldBe 1
	}
})
