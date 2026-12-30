package org.jellyfin.playback.core.backend

import org.jellyfin.playback.core.mediastream.MediaStreamAudioTrack
import org.jellyfin.playback.core.mediastream.MediaStreamSubtitleTrack
import org.jellyfin.playback.core.model.PositionInfo
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.timedevent.TimedEvent
import org.jellyfin.playback.core.ui.PlayerSubtitleView
import org.jellyfin.playback.core.ui.PlayerSurfaceView
import kotlin.time.Duration

/** Whether the asked tracks play. False when the player has no such track or can't decode it, true when none was asked for. */
data class TrackSelectionResult(
	val audioSelected: Boolean,
	val subtitleSelected: Boolean,
)

/**
 * Implementation for a media player backend. A backend is unaware of queues and can only play or
 * preload items.
 */
interface PlayerBackend {
	// UI
	fun setSurfaceView(surfaceView: PlayerSurfaceView?)
	fun setSubtitleView(surfaceView: PlayerSubtitleView?)

	// Data retrieval

	fun setListener(eventListener: PlayerBackendEventListener?)
	fun getPositionInfo(): PositionInfo

	/** Whether the current item can be played from any position, null while that is not known yet. */
	fun isSeekable(): Boolean?

	/** How the current item plays, null when nothing plays or the player can not tell. */
	fun getDiagnostics(): PlayerDiagnostics?

	// Mutation

	fun prepareItem(item: QueueEntry)
	fun playItem(item: QueueEntry)

	fun play()
	fun pause()
	fun stop()

	fun seekTo(position: Duration)

	/** End the current item as if it was played to its end. Once per playback, until the item is played or seeked again. */
	fun endItem()
	fun setScrubbing(scrubbing: Boolean)

	fun setSpeed(speed: Float)

	/**
	 * Play these tracks of the current item: [audio] null leaves the choice to the player, [subtitle] null shows none. Until the
	 * tracks of the item are known the choice waits and no subtitles show. [onResult] is called once the choice was applied, right
	 * away when it could be; never when the item is left or another choice follows before.
	 *
	 * Without a call the player chooses. Each [playItem] of another stream starts without a choice.
	 */
	fun selectTracks(
		audio: MediaStreamAudioTrack?,
		subtitle: MediaStreamSubtitleTrack?,
		onResult: (TrackSelectionResult) -> Unit,
	)

	/** By how much subtitles come later than the file says, earlier when negative. Zero again for every other item. */
	var subtitleDelay: Duration

	/** The options of the player were changed while it plays: take over what needs no new player. */
	fun applyOptions()

	fun setTimedEvents(timedEvents: List<TimedEvent>)
}

