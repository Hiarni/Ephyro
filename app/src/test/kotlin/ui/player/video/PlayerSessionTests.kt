package org.jellyfin.androidtv.ui.player.video

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.PlayerState
import org.jellyfin.playback.core.mediastream.MediaStreamService
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.model.PositionInfo
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.QueueService
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

class PlayerSessionTests : FunSpec({
	test("until the stream of the next episode is there the controls neither show nor use the position of the old one") {
		fun streamOf(entry: QueueEntry) = mockk<PlayableMediaStream> { every { queueEntry } returns entry }

		val old = QueueEntry()
		val next = QueueEntry()
		val current = MutableStateFlow<QueueEntry?>(old)
		val stream = MutableStateFlow<PlayableMediaStream?>(streamOf(old))
		val player = mockk<PlayerState>(relaxed = true) {
			every { playState } returns MutableStateFlow(PlayState.PLAYING)
			every { positionInfo } returns PositionInfo.EMPTY.copy(active = 40.minutes, duration = 45.minutes)
		}
		val queueService = mockk<QueueService> { every { entry } returns current }
		val streamService = mockk<MediaStreamService> { every { currentStream } returns stream }
		val manager = mockk<PlaybackManager> {
			every { state } returns player
			every { getService(QueueService::class) } returns queueService
			every { getService(MediaStreamService::class) } returns streamService
		}
		val session = PlayerSession(manager, mockk(relaxed = true), mockk(relaxed = true), onClose = {}, onLaunch = {})

		session.position shouldBe 40.minutes
		session.seekTo(41.minutes)
		verify(exactly = 1) { player.seek(41.minutes) }

		current.value = next
		session.position shouldBe Duration.ZERO
		session.duration shouldBe Duration.ZERO
		session.seekTo(42.minutes)
		verify(exactly = 0) { player.seek(42.minutes) }

		stream.value = streamOf(next)
		session.position shouldBe 40.minutes
		session.seekTo(43.minutes)
		verify(exactly = 1) { player.seek(43.minutes) }
	}
})
