package org.jellyfin.androidtv.ui.itemhandling

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.queueRow
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.row
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems.track
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter

class LaunchContextTests : FunSpec({
	test("a plain adapter gives its cards and the adapter position, but no query") {
		val first = row(track())
		val second = row(track())
		val button = GridButton(1, "x")
		// A mock: the leanback observable behind a real adapter needs the Android runtime
		val adapter = mockk<MutableObjectAdapter<Any>>()
		every { adapter.iterator() } answers { listOf(button, first, second).iterator() }

		LaunchContext.fromAdapter(second, adapter) shouldBe LaunchContext(items = listOf(first, second), index = 2)
	}

	test("without an adapter there is nothing to play from") {
		LaunchContext.fromAdapter(row(track()), null) shouldBe LaunchContext()
	}

	test("an entry of the music queue becomes the queue source") {
		val current = queueRow()
		val next = queueRow()
		val context = LaunchContext.fromRow(next, listOf(current, next))

		context.audioQueue shouldBe AudioQueue(next.queueEntry, 1)
		context.index shouldBe 1
	}

	test("the position is found by item id, like adapter.indexOf before") {
		val song = track()
		val clicked = row(song)
		val context = LaunchContext.fromRow(clicked, listOf(row(track()), row(song), clicked))
		context.index shouldBe 1
	}
})
