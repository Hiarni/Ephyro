package org.jellyfin.androidtv.ui.playback

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems
import org.jellyfin.androidtv.ui.playback.rewrite.PlaybackRefreshChanges
import org.jellyfin.androidtv.ui.playback.rewrite.PlaybackRefreshTracker
import org.jellyfin.androidtv.ui.playback.rewrite.applyChanges
import org.jellyfin.androidtv.ui.playback.rewrite.launchRefreshMarkers
import org.jellyfin.androidtv.ui.playback.rewrite.onStopReported
import org.jellyfin.androidtv.ui.playback.rewrite.playbackStoppedChanges
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamContainer
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.extensions.ticks
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

private val now = Instant.parse("2026-12-22T20:15:00Z")
private val clock = Clock.fixed(now, ZoneOffset.UTC)

/**
 * A stream for an entry of [kind]. Videos come from the video player screen (with stream options) unless [fromMusicPath], music
 * always from the music path, like the app queues them.
 */
private fun streamFor(
	kind: BaseItemKind,
	mediaType: MediaType = MediaType.VIDEO,
	fromMusicPath: Boolean = mediaType == MediaType.AUDIO,
): PlayableMediaStream {
	val entry = QueueEntry().apply {
		baseItem = BaseItemDto(id = UUID.randomUUID(), type = kind, mediaType = mediaType)
		if (!fromMusicPath) streamOptions = StreamOptions()
	}
	return PlayableMediaStream(
		identifier = "stream",
		conversionMethod = MediaConversionMethod.None,
		container = MediaStreamContainer("mkv"),
		tracks = emptyList(),
		queueEntry = entry,
		url = "https://example.invalid/stream",
	)
}

private fun newTracker() = PlaybackRefreshTracker(clock)

private fun playing(stream: PlayableMediaStream) = PlayerBackendEvent.PlayStateChanged(PlayState.PLAYING, stream, 0.seconds)

class PlaybackRefreshTests : FunSpec({
	test("a stopped movie sets the last playback and the movie marker") {
		playbackStoppedChanges(BaseItemKind.MOVIE, clock) shouldBe PlaybackRefreshChanges(lastPlayback = now, lastMoviePlayback = now)
	}

	test("a stopped episode sets the last playback and the tv marker") {
		playbackStoppedChanges(BaseItemKind.EPISODE, clock) shouldBe PlaybackRefreshChanges(lastPlayback = now, lastTvPlayback = now)
	}

	test("other kinds only set the last playback") {
		for (kind in listOf(BaseItemKind.VIDEO, BaseItemKind.TRAILER, BaseItemKind.MUSIC_VIDEO, null)) {
			playbackStoppedChanges(kind, clock) shouldBe PlaybackRefreshChanges(lastPlayback = now)
		}
	}

	test("ended, replaced, stopped and failed streams count as finished") {
		val stream = streamFor(BaseItemKind.EPISODE)
		val expected = PlaybackRefreshChanges(lastPlayback = now, lastTvPlayback = now)
		val events = listOf(
			PlayerBackendEvent.MediaStreamEnded(stream, 10.seconds),
			PlayerBackendEvent.MediaStreamReplaced(stream, 10.seconds),
			PlayerBackendEvent.PlayStateChanged(PlayState.STOPPED, stream, 10.seconds),
			PlayerBackendEvent.PlayStateChanged(PlayState.ERROR, stream, 10.seconds),
		)

		for (event in events) {
			val tracker = newTracker()
			tracker.onEvent(playing(stream))
			tracker.onEvent(event) shouldBe expected
		}
	}

	test("a stream that stops or fails before it ever played also becomes the last played item") {
		val events = listOf<(PlayableMediaStream) -> PlayerBackendEvent>(
			{ PlayerBackendEvent.PlayStateChanged(PlayState.STOPPED, it, 0.seconds) },
			{ PlayerBackendEvent.PlayStateChanged(PlayState.ERROR, it, 0.seconds) },
			{ PlayerBackendEvent.MediaStreamReplaced(it, 0.seconds) },
		)

		for (event in events) {
			val tracker = newTracker()
			val stream = streamFor(BaseItemKind.EPISODE)
			tracker.onEvent(PlayerBackendEvent.PlayStateChanged(PlayState.PAUSED, stream, 0.seconds)).shouldBeNull()

			val changes = tracker.onEvent(event(stream))
			changes?.lastPlayback shouldBe now
			changes?.lastTvPlayback shouldBe now
			changes?.lastPlayedItem shouldBeSameInstanceAs stream.queueEntry.baseItem
		}
	}

	test("a stream ending before it played after an earlier stream ended in the same session becomes the last played item") {
		val tracker = newTracker()
		val earlier = streamFor(BaseItemKind.EPISODE)
		tracker.onEvent(playing(earlier))
		tracker.onEvent(PlayerBackendEvent.MediaStreamReplaced(earlier, 10.seconds))

		val next = streamFor(BaseItemKind.EPISODE)
		tracker.onEvent(PlayerBackendEvent.PlayStateChanged(PlayState.STOPPED, next, 0.seconds))?.lastPlayedItem shouldBeSameInstanceAs
			next.queueEntry.baseItem
	}

	test("an unstarted stream ending while another one plays does not take over the last played item") {
		val tracker = newTracker()
		val running = streamFor(BaseItemKind.EPISODE)
		tracker.onEvent(playing(running))

		val other = streamFor(BaseItemKind.EPISODE)
		tracker.onEvent(PlayerBackendEvent.MediaStreamReplaced(other, 0.seconds)) shouldBe
			PlaybackRefreshChanges(lastPlayback = now, lastTvPlayback = now)
	}

	test("music sets no marker when it starts, ends, is replaced, stops or fails") {
		val events = listOf<(PlayableMediaStream) -> PlayerBackendEvent>(
			{ playing(it) },
			{ PlayerBackendEvent.MediaStreamEnded(it, 10.seconds) },
			{ PlayerBackendEvent.MediaStreamReplaced(it, 10.seconds) },
			{ PlayerBackendEvent.PlayStateChanged(PlayState.STOPPED, it, 10.seconds) },
			{ PlayerBackendEvent.PlayStateChanged(PlayState.ERROR, it, 0.seconds) },
		)

		for (kind in listOf(BaseItemKind.AUDIO, BaseItemKind.AUDIO_BOOK)) {
			val tracker = newTracker()
			val stream = streamFor(kind, MediaType.AUDIO)
			for (event in events) tracker.onEvent(event(stream)).shouldBeNull()
		}
	}

	test("a track change leaves the markers of the episode watched before untouched") {
		// Episode A watched in the old player, then an album plays on: the details page of another episode must not load A
		val earlier = now.minusSeconds(3600)
		val episode = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE)
		val service = DataRefreshService().apply {
			lastPlayback = earlier
			lastTvPlayback = earlier
			lastPlayedItem = episode
		}
		val events = MutableSharedFlow<PlayerBackendEvent>(extraBufferCapacity = Int.MAX_VALUE)
		val job = events.launchRefreshMarkers(CoroutineScope(Dispatchers.Unconfined), newTracker(), service)

		val first = streamFor(BaseItemKind.AUDIO, MediaType.AUDIO)
		val second = streamFor(BaseItemKind.AUDIO, MediaType.AUDIO)
		events.tryEmit(playing(first))
		events.tryEmit(PlayerBackendEvent.MediaStreamReplaced(first, 200.seconds))
		events.tryEmit(playing(second))
		events.tryEmit(PlayerBackendEvent.MediaStreamEnded(second, 180.seconds))
		events.tryEmit(PlayerBackendEvent.PlayStateChanged(PlayState.STOPPED, second, 180.seconds))

		service.lastPlayback shouldBe earlier
		service.lastTvPlayback shouldBe earlier
		service.lastMoviePlayback.shouldBeNull()
		service.lastPlayedItem shouldBeSameInstanceAs episode
		job.cancel()
	}

	test("an episode after music still sets its markers") {
		val tracker = newTracker()
		val track = streamFor(BaseItemKind.AUDIO, MediaType.AUDIO)
		tracker.onEvent(playing(track))
		tracker.onEvent(PlayerBackendEvent.MediaStreamReplaced(track, 10.seconds))

		val episode = streamFor(BaseItemKind.EPISODE)
		tracker.onEvent(playing(episode))?.lastPlayedItem shouldBeSameInstanceAs episode.queueEntry.baseItem
		tracker.onEvent(PlayerBackendEvent.MediaStreamEnded(episode, 10.seconds)) shouldBe
			PlaybackRefreshChanges(lastPlayback = now, lastTvPlayback = now)
	}

	test("a video from a mixed music list sets no marker either, whatever the switch for the new video player says") {
		// PlaybackLauncher sends the whole list to the music path once one item is audio; there no video ever set a marker
		val events = listOf<(PlayableMediaStream) -> PlayerBackendEvent>(
			{ playing(it) },
			{ PlayerBackendEvent.MediaStreamEnded(it, 10.seconds) },
			{ PlayerBackendEvent.MediaStreamReplaced(it, 10.seconds) },
			{ PlayerBackendEvent.PlayStateChanged(PlayState.STOPPED, it, 10.seconds) },
			{ PlayerBackendEvent.PlayStateChanged(PlayState.ERROR, it, 0.seconds) },
		)

		for (kind in listOf(BaseItemKind.MUSIC_VIDEO, BaseItemKind.VIDEO, BaseItemKind.EPISODE, BaseItemKind.MOVIE)) {
			val tracker = newTracker()
			val stream = streamFor(kind, fromMusicPath = true)
			for (event in events) tracker.onEvent(event(stream)).shouldBeNull()
		}
	}

	test("a music video from the video player screen sets its markers") {
		val tracker = newTracker()
		val clip = streamFor(BaseItemKind.MUSIC_VIDEO)

		tracker.onEvent(playing(clip))?.lastPlayedItem shouldBeSameInstanceAs clip.queueEntry.baseItem
		tracker.onEvent(PlayerBackendEvent.MediaStreamEnded(clip, 10.seconds)) shouldBe PlaybackRefreshChanges(lastPlayback = now)
	}

	test("pausing and video size changes set nothing") {
		val tracker = newTracker()
		val stream = streamFor(BaseItemKind.MOVIE)

		tracker.onEvent(PlayerBackendEvent.PlayStateChanged(PlayState.PAUSED, stream, 5.seconds)).shouldBeNull()
		tracker.onEvent(PlayerBackendEvent.VideoSizeChanged(1920, 1080)).shouldBeNull()
		tracker.onEvent(PlayerBackendEvent.PlayStateChanged(PlayState.STOPPED, null, null)).shouldBeNull()
	}

	test("the start of a stream remembers the last played item once") {
		val tracker = newTracker()
		val stream = streamFor(BaseItemKind.EPISODE)

		tracker.onEvent(playing(stream))?.lastPlayedItem shouldBeSameInstanceAs stream.queueEntry.baseItem
		tracker.onEvent(PlayerBackendEvent.PlayStateChanged(PlayState.PAUSED, stream, 5.seconds)).shouldBeNull()
		tracker.onEvent(playing(stream)).shouldBeNull()

		val next = streamFor(BaseItemKind.EPISODE)
		tracker.onEvent(playing(next))?.lastPlayedItem shouldBeSameInstanceAs next.queueEntry.baseItem
	}

	test("a stream played again after it ended counts as a new start") {
		val tracker = newTracker()
		val stream = streamFor(BaseItemKind.MOVIE)
		tracker.onEvent(playing(stream))
		tracker.onEvent(PlayerBackendEvent.MediaStreamEnded(stream, 10.seconds))

		tracker.onEvent(playing(stream))?.lastPlayedItem shouldBeSameInstanceAs stream.queueEntry.baseItem
	}

	test("changes only overwrite the markers they carry") {
		val earlier = now.minusSeconds(3600)
		val item = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.EPISODE)
		val service = DataRefreshService().apply {
			lastPlayback = earlier
			lastMoviePlayback = earlier
			lastTvPlayback = earlier
			lastPlayedItem = item
		}

		service.applyChanges(PlaybackRefreshChanges(lastPlayback = now, lastTvPlayback = now))

		service.lastPlayback shouldBe now
		service.lastTvPlayback shouldBe now
		service.lastMoviePlayback shouldBe earlier
		service.lastPlayedItem shouldBeSameInstanceAs item
	}

	test("the markers are set while the backend reports the stop, not a message later") {
		// Unconfined runs the collector inside tryEmit like Main.immediate does on the main thread
		val events = MutableSharedFlow<PlayerBackendEvent>(extraBufferCapacity = Int.MAX_VALUE)
		val service = DataRefreshService()
		val job = events.launchRefreshMarkers(CoroutineScope(Dispatchers.Unconfined), newTracker(), service)
		val stream = streamFor(BaseItemKind.EPISODE)

		events.tryEmit(PlayerBackendEvent.PlayStateChanged(PlayState.STOPPED, stream, 10.seconds))

		service.lastPlayback shouldBe now
		service.lastTvPlayback shouldBe now
		// Until the server knows it
		val item = requireNotNull(stream.queueEntry.baseItem).copy(userData = ItemTestItems.userData(played = false, favorite = false))
		fun position(asked: Instant) = service.withOwnPosition(item, asked).userData?.playbackPositionTicks?.ticks
		val asked = Instant.now()
		position(asked) shouldBe 10.seconds
		service.onStopReported(item.id, told = false)
		position(asked) shouldBe 10.seconds
		Thread.sleep(5)
		service.onStopReported(item.id, told = true)
		// An answer from before may not know it, one from after does
		position(asked) shouldBe 10.seconds
		position(Instant.now()) shouldBe Duration.ZERO
		job.cancel()
	}
})
