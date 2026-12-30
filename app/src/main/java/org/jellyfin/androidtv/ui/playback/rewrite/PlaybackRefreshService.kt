package org.jellyfin.androidtv.ui.playback.rewrite

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.plus
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.plugin.PlayerService
import org.jellyfin.playback.jellyfin.playsession.toRemember
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.time.Clock
import java.time.Instant
import java.util.UUID
import kotlin.time.Duration

/**
 * Changes to the [DataRefreshService] markers caused by one player event. Null fields stay as they are.
 */
data class PlaybackRefreshChanges(
	val lastPlayback: Instant? = null,
	val lastMoviePlayback: Instant? = null,
	val lastTvPlayback: Instant? = null,
	val lastPlayedItem: BaseItemDto? = null,
)

/**
 * Markers for a stream that finished (ended, replaced by the next entry, stopped or failed), like ReportingHelper.reportStopped:
 * the last playback always, movies and episodes also their own marker. The music path never gets here, see [PlaybackRefreshTracker].
 */
fun playbackStoppedChanges(kind: BaseItemKind?, clock: Clock): PlaybackRefreshChanges {
	val now = Instant.now(clock)
	return PlaybackRefreshChanges(
		lastPlayback = now,
		lastMoviePlayback = now.takeIf { kind == BaseItemKind.MOVIE },
		lastTvPlayback = now.takeIf { kind == BaseItemKind.EPISODE },
	)
}

/**
 * Whether [event] means the stream is over for the refresh markers. Pausing is not.
 */
val PlayerBackendEvent.endsStream: Boolean
	get() = when (this) {
		is PlayerBackendEvent.MediaStreamEnded,
		is PlayerBackendEvent.MediaStreamReplaced -> true

		is PlayerBackendEvent.PlayStateChanged -> state == PlayState.STOPPED || state == PlayState.ERROR
		is PlayerBackendEvent.VideoSizeChanged -> false
	}

internal val PlayerBackendEvent.eventStream: PlayableMediaStream?
	get() = when (this) {
		is PlayerBackendEvent.MediaStreamEnded -> stream
		is PlayerBackendEvent.MediaStreamReplaced -> stream
		is PlayerBackendEvent.PlayStateChanged -> stream
		is PlayerBackendEvent.VideoSizeChanged -> null
	}

/** Where the next start goes on: from the beginning after the end. */
private val PlayerBackendEvent.endPosition: Duration?
	get() = when (this) {
		is PlayerBackendEvent.MediaStreamEnded -> Duration.ZERO
		is PlayerBackendEvent.MediaStreamReplaced -> stream.toRemember(position)
		is PlayerBackendEvent.PlayStateChanged -> position?.let { stream?.toRemember(it) }
		is PlayerBackendEvent.VideoSizeChanged -> null
	}

/**
 * Turns the player events into marker changes. The start of a stream (its first play state PLAYING, not a resume after pausing)
 * remembers the item as last played, like PlaybackController did for the details page. A stream that ends without having started
 * (and with no other stream running) is remembered at its end instead, so whenever the last playback is set the last played item
 * belongs to it, as with the old player.
 *
 * The music path (see [isMusicPath]) sets no marker at all: music always plays in this player, also with the new video player
 * switched off, and neither it nor a video a mixed list brought along ever set one there. A track change would otherwise make the
 * details page of an episode load the episode played last and move the focus on the other details pages. [isMusicPath] tells for
 * the entry of the event.
 */
class PlaybackRefreshTracker(
	private val clock: Clock = Clock.systemUTC(),
) {
	private var startedStream: PlayableMediaStream? = null

	fun onEvent(event: PlayerBackendEvent): PlaybackRefreshChanges? {
		val stream = event.eventStream ?: return null
		val item = stream.queueEntry.baseItem ?: return null
		if (isMusicPath(stream.queueEntry)) return null

		return when {
			event.endsStream -> {
				val started = startedStream
				if (started === stream) startedStream = null
				val changes = playbackStoppedChanges(item.type, clock)
				// A stream that ends before it ever played (Back while buffering, an error before the first frame) still sets the
				// last playback, so it also becomes the last played item: the details page must never pair the new time with an
				// older item. Not while another stream runs, its item is the one that counts
				if (started == null) changes.copy(lastPlayedItem = item) else changes
			}

			event is PlayerBackendEvent.PlayStateChanged && event.state == PlayState.PLAYING -> {
				if (startedStream === stream) return null
				startedStream = stream
				PlaybackRefreshChanges(lastPlayedItem = item)
			}

			else -> null
		}
	}
}

fun DataRefreshService.applyChanges(changes: PlaybackRefreshChanges) {
	changes.lastPlayback?.let { lastPlayback = it }
	changes.lastMoviePlayback?.let { lastMoviePlayback = it }
	changes.lastTvPlayback?.let { lastTvPlayback = it }
	changes.lastPlayedItem?.let { lastPlayedItem = it }
}

/** The server knows where [item] was stopped ([told]), or can not be told now: the pages need not wait any longer. */
fun DataRefreshService.onStopReported(item: UUID?, told: Boolean) {
	playbackReported(item.takeIf { told })
	if (told && item != null) userDataChanged(listOf(item))
}

/**
 * Write the markers for every event in [scope]. On a dispatcher that does not post (Main.immediate on the main thread) they are set
 * while the backend reports the event, e.g. still inside the stop in the player's onStop, before the screen below resumes and reads
 * them (the pages check lastPlayback when they come back), like the old player did.
 */
internal fun Flow<PlayerBackendEvent>.launchRefreshMarkers(
	scope: CoroutineScope,
	tracker: PlaybackRefreshTracker,
	dataRefreshService: DataRefreshService,
): Job = onEach { event ->
	val changes = tracker.onEvent(event) ?: return@onEach
	dataRefreshService.applyChanges(changes)
	if (changes.lastPlayback != null) {
		val item = event.eventStream?.queueEntry?.baseItem
		dataRefreshService.playbackEnded(item?.id, event.endPosition, episode = item?.type == BaseItemKind.EPISODE)
	}
}.launchIn(scope)

/**
 * Writes the [DataRefreshService] markers for the new player, so home rows, the library grid and the details page refresh after
 * playback like they do after the old player (PlaybackController and ReportingHelper write them there).
 */
class PlaybackRefreshService(
	private val dataRefreshService: DataRefreshService,
	clock: Clock = Clock.systemUTC(),
) : PlayerService() {
	private val tracker = PlaybackRefreshTracker(clock)

	override suspend fun onInitialize() {
		// The screens read the markers on the main thread. Immediate, so they are set before the next screen resumes, not a message later
		state.backendEvents.launchRefreshMarkers(coroutineScope + Dispatchers.Main.immediate, tracker, dataRefreshService)
	}
}
