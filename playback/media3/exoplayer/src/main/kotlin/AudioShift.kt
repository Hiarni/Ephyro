package org.jellyfin.playback.media3.exoplayer

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import kotlin.time.Duration

/** By how much the sound comes later than the picture, earlier when negative. Written by the app, read by the player's thread. */
class AudioShift {
	@Volatile
	var delay: Duration = Duration.ZERO
}

/**
 * The player shows the picture by the clock of the sound. This one tells it another time, so the picture moves and the sound is
 * left as it is: that also works for sound a receiver decodes. Tunneled playback has a clock of its own and ignores it.
 */
@OptIn(UnstableApi::class)
internal class ShiftedAudioSink(sink: AudioSink, private val shift: AudioShift) : ForwardingAudioSink(sink) {
	/** Time of the first sound since the player started or jumped. */
	private var startUs = C.TIME_UNSET

	override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
		val positionUs = super.getCurrentPositionUs(sourceEnded)
		// The position counts the time of the video, and twice as much of it passes at double speed
		val delayUs = (shift.delay * playbackParameters.speed.toDouble()).inWholeMicroseconds
		if (positionUs == AudioSink.CURRENT_POSITION_NOT_SET || delayUs == 0L || startUs == C.TIME_UNSET) return positionUs
		// Never before the place the player jumped to: the picture waits there until the sound is far enough
		return maxOf(positionUs + delayUs, minOf(startUs, positionUs))
	}

	override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
		if (startUs == C.TIME_UNSET) startUs = presentationTimeUs
		return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
	}

	override fun flush() {
		startUs = C.TIME_UNSET
		super.flush()
	}

	override fun reset() {
		startUs = C.TIME_UNSET
		super.reset()
	}
}
