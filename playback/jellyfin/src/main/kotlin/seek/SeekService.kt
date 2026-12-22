package org.jellyfin.playback.jellyfin.seek

import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamService
import org.jellyfin.playback.core.plugin.PlayerCommandHandler
import org.jellyfin.playback.core.plugin.SeekKind
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.jellyfin.mediastream.StreamRestartService
import org.jellyfin.playback.jellyfin.mediastream.isLiveTvChannel
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.isVideoPlayback
import org.jellyfin.sdk.model.extensions.ticks
import timber.log.Timber
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** What a seek does, see [decideSeek]. */
sealed interface SeekDecision {
	/** The player seeks by itself. */
	data class Seek(val position: Duration) : SeekDecision

	/** The player can't seek in this transcode: request it again from [position] on. */
	data class ReResolve(val position: Duration) : SeekDecision

	/** The item is over. */
	data object Next : SeekDecision
}

private val SKIP_END_THRESHOLD = 100.milliseconds
private val RELATIVE_END_DISTANCE = 1.seconds

/**
 * Seek to [target] with the thresholds of the legacy player (PlaybackController.seek and Utils.getSafeSeekPosition): a skip that ends
 * in the last 100 ms goes on with the next item, any other seek ends at the [duration], and fast forward one second before it.
 * [duration] is null when unknown. [seekable] is null until the player knows, it keeps the position then.
 *
 * A file the player can't seek in is left to the player: requested again it would only start over.
 */
fun decideSeek(
	target: Duration,
	kind: SeekKind,
	duration: Duration?,
	seekable: Boolean?,
	conversionMethod: MediaConversionMethod,
): SeekDecision {
	var position = target.coerceAtLeast(Duration.ZERO)

	if (duration != null) {
		if (kind == SeekKind.SKIP && position >= duration - SKIP_END_THRESHOLD) return SeekDecision.Next
		if (position >= duration) position = when (kind) {
			SeekKind.RELATIVE -> (duration - RELATIVE_END_DISTANCE).coerceAtLeast(Duration.ZERO)
			else -> duration
		}
	}

	return when {
		seekable == false && conversionMethod != MediaConversionMethod.None -> SeekDecision.ReResolve(position)
		else -> SeekDecision.Seek(position)
	}
}

/**
 * Seeks in videos like the legacy player, see [decideSeek]. Live TV and the music path are left to the player.
 */
class SeekService(
	private val streamRestartService: StreamRestartService,
) : PlayerCommandHandler() {
	override fun onSeek(to: Duration, kind: SeekKind): Boolean {
		val stream = manager.getService<MediaStreamService>()?.currentStream?.value ?: return false
		val entry = stream.queueEntry
		// The player may still be on the item before
		if (!entry.isVideoPlayback || entry.baseItem?.isLiveTvChannel == true || manager.queue.entry.value !== entry) return false

		val duration = state.positionInfo.duration.takeIf { it > Duration.ZERO } ?: entry.baseItem?.runTimeTicks?.ticks
		val decision = decideSeek(to, kind, duration, manager.backend.isSeekable(), stream.conversionMethod)
		Timber.i("Seeking to $to: $decision")

		when (decision) {
			is SeekDecision.Seek -> {
				streamRestartService.moveTo(entry, decision.position)
				manager.backend.seekTo(decision.position)
			}

			is SeekDecision.ReResolve -> streamRestartService.restart(entry, decision.position) { it }
			SeekDecision.Next -> manager.backend.endItem()
		}
		return true
	}
}
