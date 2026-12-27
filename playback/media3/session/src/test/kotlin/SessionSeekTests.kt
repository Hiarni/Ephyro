package org.jellyfin.playback.media3.session

import androidx.media3.common.C
import androidx.media3.common.Player
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import org.jellyfin.playback.core.queue.Queue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

class SessionSeekTests : FunSpec({
	fun queue() = mockk<Queue> {
		coEvery { next(any(), any()) } returns null
		coEvery { previous() } returns null
	}

	test("Next and previous without another entry leave the position alone") {
		val queue = queue()
		val seeks = mutableListOf<Duration>()
		queue.handleSessionSeek(C.INDEX_UNSET, C.TIME_UNSET, Player.COMMAND_SEEK_TO_NEXT, seeks::add)
		queue.handleSessionSeek(0, 0, Player.COMMAND_SEEK_TO_PREVIOUS, seeks::add)
		seeks.shouldBeEmpty()
		coVerify(exactly = 1) { queue.next(any(), any()) }
		coVerify(exactly = 1) { queue.previous() }
	}

	test("Seeking inside the entry goes to the position, the default position is the start") {
		val queue = queue()
		val seeks = mutableListOf<Duration>()
		queue.handleSessionSeek(0, 90_000, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, seeks::add)
		queue.handleSessionSeek(0, C.TIME_UNSET, Player.COMMAND_SEEK_TO_DEFAULT_POSITION, seeks::add)
		queue.handleSessionSeek(C.INDEX_UNSET, C.TIME_UNSET, Player.COMMAND_SEEK_BACK, seeks::add)
		seeks shouldContainExactly listOf(90.seconds, Duration.ZERO)
	}
})
