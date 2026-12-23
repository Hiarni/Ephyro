package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.ui.base.badge.CardBadgeCategory
import org.jellyfin.androidtv.ui.base.badge.CardBadgeKind
import org.jellyfin.androidtv.ui.base.badge.CardBadgeLook
import org.jellyfin.androidtv.ui.tv.card.nowPlayingProgress
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamContainer
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.mediastream.mediaStream
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.model.PositionInfo
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class NowPlayingProgressTests : FunSpec({
	fun entry(type: MediaType) = QueueEntry().apply {
		baseItem = detailItem(BaseItemKind.AUDIO).copy(mediaType = type)
	}

	fun QueueEntry.withStream() = apply {
		mediaStream = PlayableMediaStream(
			identifier = "stream",
			conversionMethod = MediaConversionMethod.None,
			container = MediaStreamContainer("mp3"),
			tracks = emptyList(),
			queueEntry = this,
			url = "https://example.invalid/stream",
		)
	}

	class Player(scope: TestScope, first: QueueEntry?) {
		val entry = MutableStateFlow(first)
		val playState = MutableStateFlow(PlayState.PLAYING)
		var position = Duration.ZERO
		val seen = mutableListOf<Pair<UUID?, Float>>()

		init {
			scope.backgroundScope.launch {
				nowPlayingProgress(entry, playState) { PositionInfo(position, position, 100.seconds) }.collect { seen += it }
			}
			scope.runCurrent()
		}
	}

	test("the card of the song goes along while it plays and stands still when it is paused") {
		runTest {
			val song = entry(MediaType.AUDIO).withStream()
			val id = song.baseItem?.id
			val player = Player(this, song)
			player.seen shouldBe listOf(id to 0f)
			player.position = 50.seconds
			advanceTimeBy(1.seconds)
			runCurrent()
			player.seen.last() shouldBe (id to 0.5f)

			player.playState.value = PlayState.PAUSED
			runCurrent()
			val count = player.seen.size
			advanceTimeBy(10.seconds)
			runCurrent()
			player.seen.size shouldBe count
			player.seen.last() shouldBe (id to 0.5f)

			// A jump while paused shows as well
			player.position = 80.seconds
			advanceTimeBy(1.seconds)
			runCurrent()
			player.seen.last() shouldBe (id to 0.8f)
		}
	}

	test("the next song does not start with the position of the one before") {
		runTest {
			val player = Player(this, entry(MediaType.AUDIO).withStream())
			player.position = 99.seconds
			val next = entry(MediaType.AUDIO)
			player.entry.value = next
			runCurrent()
			player.seen.last() shouldBe (next.baseItem?.id to Float.NaN)
			next.withStream()
			player.position = 1.seconds
			advanceTimeBy(1.seconds)
			runCurrent()
			player.seen.last() shouldBe (next.baseItem?.id to 0.01f)
		}
	}

	test("videos, a stopped player and an empty queue have none") {
		runTest {
			val player = Player(this, entry(MediaType.VIDEO).withStream())
			player.seen.last() shouldBe (null to Float.NaN)
			player.entry.value = entry(MediaType.AUDIO).withStream()
			player.playState.value = PlayState.STOPPED
			runCurrent()
			player.seen.last() shouldBe (null to Float.NaN)
			player.entry.value = null
			runCurrent()
			player.seen.last() shouldBe (null to Float.NaN)
		}
	}

	test("the badge settings let the card of a song show its progress") {
		CardBadgeLook.Default.colorFor(CardBadgeKind.PROGRESS, CardBadgeCategory.MUSIC).shouldNotBeNull()
	}
})
