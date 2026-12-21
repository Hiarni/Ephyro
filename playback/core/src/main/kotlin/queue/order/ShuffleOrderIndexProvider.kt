package org.jellyfin.playback.core.queue.order

import kotlin.math.min

internal class ShuffleOrderIndexProvider : OrderIndexProvider {
	private val nextIndices = mutableListOf<Int>()

	override fun reset() = nextIndices.clear()

	override fun provideIndices(
		amount: Int,
		size: Int,
		playedIndices: Collection<Int>,
		currentIndex: Int,
	): Collection<Int> {
		// Every index that is neither played nor playing; 0 until size, an index equal to size doesn't exist
		val remainingIndices = (0 until size).filterNot { it in playedIndices || it == currentIndex }
		// Planned indices that were played or removed in the meantime are no longer valid
		nextIndices.retainAll { it in remainingIndices }
		val candidates = remainingIndices.filterNot { it in nextIndices }.toMutableList()

		return List(min(amount, remainingIndices.size)) { i ->
			if (i < nextIndices.size) {
				nextIndices[i]
			} else {
				val index = candidates.random()
				candidates.remove(index)
				nextIndices.add(index)
				index
			}
		}
	}

	override fun notifyRemoved(index: Int) {
		nextIndices.removeAll { it == index }
		nextIndices.replaceAll { if (it > index) it - 1 else it }
	}

	override fun useNextIndex() {
		nextIndices.removeAt(0)
	}
}
