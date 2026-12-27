package org.jellyfin.playback.jellyfin.playbackevent

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** What to do about a player error, see [PlaybackErrorPolicy]. */
sealed interface PlaybackErrorDecision {
	/** Resolve the stream again without the ways of playing that failed. */
	data class Retry(
		val enableDirectPlay: Boolean,
		val enableDirectStream: Boolean,
		/** False: the server has to make the picture and the sound anew, the player failed with the original ones in another container. */
		val allowStreamCopy: Boolean,
		/** Live TV played directly and failed: from now on the server transcodes this channel. */
		val liveDirectFailed: Boolean = false,
	) : PlaybackErrorDecision

	/** Too many errors in a row. */
	data object GiveUp : PlaybackErrorDecision
}

/**
 * Counts the player errors of one entry like the legacy player (PlaybackController.playerErrorEncountered): the first retry goes
 * without direct play, the second also without direct stream, the third error gives up. More than [window] since the error before
 * means playback had recovered, the count starts over. Another entry starts over too.
 *
 * A live channel that was played directly is transcoded from the first error on.
 */
class PlaybackErrorPolicy(
	private val timeSource: TimeSource = TimeSource.Monotonic,
	private val window: Duration = 30.seconds,
) {
	private companion object {
		const val MAX_ERRORS = 3
	}

	private var entry: Any? = null
	private var errors = 0
	private var lastError: TimeMark? = null
	private var liveDirectFailed = false

	/**
	 * An error while playing [entry] (compared by identity). [liveDirect] tells that it is a live channel that may be played directly.
	 */
	fun onError(entry: Any, liveDirect: Boolean): PlaybackErrorDecision {
		if (this.entry !== entry) reset()
		this.entry = entry

		if (lastError?.let { it.elapsedNow() > window } == true) errors = 0
		errors++
		lastError = timeSource.markNow()

		if (errors >= MAX_ERRORS) return PlaybackErrorDecision.GiveUp

		if (liveDirect) liveDirectFailed = true
		return PlaybackErrorDecision.Retry(
			enableDirectPlay = false,
			enableDirectStream = errors < 2 && !liveDirectFailed,
			allowStreamCopy = errors < 2,
			liveDirectFailed = liveDirect,
		)
	}

	fun reset() {
		entry = null
		errors = 0
		lastError = null
		liveDirectFailed = false
	}
}
