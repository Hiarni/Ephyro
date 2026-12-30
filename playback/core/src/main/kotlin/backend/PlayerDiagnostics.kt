package org.jellyfin.playback.core.backend

import kotlin.time.Duration

/** What the player measures while it plays. The counts only grow; how fast they do says how well it runs. */
data class PlayerDiagnostics(
	/** Pictures that were shown since the video started. */
	val shownFrames: Int,
	/** Pictures that came too late to be shown. */
	val droppedFrames: Int,
	/** How often the sound ran dry. */
	val audioGaps: Int,
	/** How much is loaded ahead. */
	val buffered: Duration,
	/** Bytes that were loaded since the session began. */
	val loadedBytes: Long,
	/** Pictures per second as the file says. */
	val frameRate: Float?,
	/** Name of the decoder the device uses for the picture. */
	val videoDecoder: String?,
	/** The sound goes to the TV or receiver as it is in the file; null while nothing plays. */
	val audioPassthrough: Boolean?,
)
