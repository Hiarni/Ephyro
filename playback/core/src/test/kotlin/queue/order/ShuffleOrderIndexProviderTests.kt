package org.jellyfin.playback.core.queue.order

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeIn
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.collections.shouldNotContain
import io.kotest.matchers.shouldBe

class ShuffleOrderIndexProviderTests : FunSpec({
	test("Plays every index exactly once and never one past the end") {
		repeat(200) {
			val provider = ShuffleOrderIndexProvider()
			val played = mutableListOf<Int>()
			var current = 0
			while (true) {
				val next = provider.provideIndices(1, 10, played, current).firstOrNull() ?: break
				next shouldBeIn (0 until 10).toList()
				provider.useNextIndex()
				played.add(current)
				current = next
			}
			played.add(current)
			played shouldContainExactlyInAnyOrder (0 until 10).toList()
		}
	}

	test("Never returns the playing index") {
		repeat(200) {
			ShuffleOrderIndexProvider().provideIndices(5, 6, emptyList(), 2) shouldNotContain 2
		}
	}

	test("Peeking twice returns the same planned indices") {
		val provider = ShuffleOrderIndexProvider()
		val first = provider.provideIndices(3, 20, emptyList(), 0)
		provider.provideIndices(3, 20, emptyList(), 0) shouldBe first
		first shouldHaveSize 3
	}
})
