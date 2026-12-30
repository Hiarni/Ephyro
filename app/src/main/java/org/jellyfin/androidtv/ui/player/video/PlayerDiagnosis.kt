package org.jellyfin.androidtv.ui.player.video

import org.jellyfin.playback.core.backend.PlayerDiagnostics
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** How the video runs, in a word. */
enum class PlayerVerdict {
	GOOD,

	/** What is loaded ahead runs out, or the video waits for it. */
	SLOW_NETWORK,

	/** Pictures come too late to be shown. */
	SLOW_DEVICE,
}

/** One look at the player: [waiting] for data, or [running] so the counts mean something. */
data class DiagnosisSample(val values: PlayerDiagnostics, val waiting: Boolean, val running: Boolean)

/** The last minute of a video, one sample a second. */
data class PlayerDiagnosis(val samples: List<DiagnosisSample> = emptyList()) {
	val latest: PlayerDiagnostics? get() = samples.lastOrNull()?.values

	/** Pictures lost from one second to the next. A new decoder counts from zero again. */
	val dropped: List<Int> get() = samples.zipWithNext { before, after ->
		(after.values.droppedFrames - before.values.droppedFrames).coerceAtLeast(0)
	}

	/** Bits a second over the last while: the player loads in blocks, a single second says little. */
	val bitsPerSecond: Long?
		get() {
			val recent = samples.takeLast(WINDOW + 1)
			if (recent.size < 2) return null
			return (recent.last().values.loadedBytes - recent.first().values.loadedBytes).coerceAtLeast(0) * Byte.SIZE_BITS / (recent.size - 1)
		}

	fun plus(sample: DiagnosisSample) = PlayerDiagnosis((samples + sample).takeLast(SAMPLES))

	/** [atEnd]: all of the video is loaded, so nothing is missing however little it is. Null until there is something to go by. */
	fun verdict(atEnd: Boolean, live: Boolean): PlayerVerdict? {
		val recent = samples.takeLast(WINDOW + 1)
		if (recent.size < 2) return null
		val now = recent.last().values.buffered
		// More than playing can use up: the user jumped, and it only has to grow from there
		val jumped = recent.zipWithNext().any { (before, after) -> before.values.buffered - after.values.buffered > JUMP }
		// A channel never has much ahead
		val runsOut = !live && !atEnd && !jumped && recent.last().running && recent.size > WINDOW && now < LOW_BUFFER && now < recent.first().values.buffered
		if (recent.takeLast(WAITING_SAMPLES).let { it.size == WAITING_SAMPLES && it.all { sample -> sample.waiting } } || runsOut) return PlayerVerdict.SLOW_NETWORK

		val losses = dropped.takeLast(WINDOW)
		val lost = losses.sum()
		val shown = recent.zipWithNext { before, after -> (after.values.shownFrames - before.values.shownFrames).coerceAtLeast(0) }.sum()
		// All at once they come from a jump, with the sound shifted it skips some
		return if (losses.count { it > 0 } >= MIN_SECONDS && lost > MIN_LOST && lost > (lost + shown) * LOST_SHARE) PlayerVerdict.SLOW_DEVICE else PlayerVerdict.GOOD
	}

	companion object {
		const val SAMPLES = 60
		private const val WINDOW = 10
		private const val WAITING_SAMPLES = 3
		private const val MIN_LOST = 5
		private const val MIN_SECONDS = 3
		private const val LOST_SHARE = 0.03
		private val LOW_BUFFER: Duration = 5.seconds
		private val JUMP: Duration = 3.seconds
	}
}
