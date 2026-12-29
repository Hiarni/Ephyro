package org.jellyfin.playback.jellyfin.seek

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.playback.core.element.ElementKey
import org.jellyfin.playback.core.element.element
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamService
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.plugin.PlayerCommandHandler
import org.jellyfin.playback.core.plugin.SeekKind
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.jellyfin.mediastream.StreamRestartService
import org.jellyfin.playback.jellyfin.mediastream.isLiveTvChannel
import org.jellyfin.playback.jellyfin.queue.TranscodePolicy
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.isVideoPlayback
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.sdk.model.extensions.ticks
import timber.log.Timber
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private val missedStartKey = ElementKey<Duration>("MissedStart")

/** Where this entry was to go on when its file turned out to play from the beginning only. A converted stream still gets there. */
internal var QueueEntry.missedStart by element(missedStartKey)

/** What a seek does, see [decideSeek]. */
sealed interface SeekDecision {
	/** The player seeks by itself. */
	data class Seek(val position: Duration) : SeekDecision

	/** The player can't seek in this stream: request it again from [position] on. */
	data class ReResolve(val position: Duration) : SeekDecision

	/** The item is over. */
	data object Next : SeekDecision

	/** Not possible here, and the player would only start over: go on playing. */
	data object Stay : SeekDecision
}

private val SKIP_END_THRESHOLD = 100.milliseconds
private val RELATIVE_END_DISTANCE = 1.seconds

/**
 * Seek to [target] with the thresholds of the legacy player (PlaybackController.seek): a skip that ends
 * in the last 100 ms goes on with the next item, any other seek ends at the [duration], and fast forward one second before it.
 * [duration] is null when unknown. [seekable] is null until the player knows, it keeps the position then.
 *
 * A file the player can't seek in (it has no index) is requested again too, for the server to repack it. Without permission for that
 * ([mayConvert]) only its beginning can be reached.
 */
fun decideSeek(
	target: Duration,
	kind: SeekKind,
	duration: Duration?,
	seekable: Boolean?,
	conversionMethod: MediaConversionMethod,
	mayConvert: Boolean = true,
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
		seekable != false -> SeekDecision.Seek(position)
		conversionMethod != MediaConversionMethod.None -> SeekDecision.ReResolve(position)
		position == Duration.ZERO -> SeekDecision.Seek(position)
		mayConvert -> SeekDecision.ReResolve(position)
		else -> SeekDecision.Stay
	}
}

/**
 * Seeks in videos like the legacy player, see [decideSeek]. Live TV and the music path are left to the player.
 *
 * Whether it can seek in a file the player only knows once it is loaded. A position asked for before, like the one to resume at, is
 * made up for then.
 */
class SeekService(
	private val streamRestartService: StreamRestartService,
	private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
) : PlayerCommandHandler() {
	private companion object {
		val SEEKABLE_CHECK_INTERVAL = 100.milliseconds
		val SEEKABLE_CHECK_TIMEOUT = 60.seconds
	}

	/** The last position the player was asked for while it did not know whether it can seek. */
	private var early: Duration? = null

	override suspend fun onInitialize() {
		coroutineScope.launch(mainDispatcher) {
			manager.getService<MediaStreamService>()?.currentStream?.collectLatest { stream ->
				early = null
				if (stream != null) seekOnceKnown(stream)
			}
		}
	}

	private suspend fun seekOnceKnown(stream: PlayableMediaStream) {
		val entry = stream.queueEntry
		if (stream.conversionMethod != MediaConversionMethod.None || !entry.isVideoPlayback || entry.baseItem?.isLiveTvChannel == true) return

		val seekable = withTimeoutOrNull(SEEKABLE_CHECK_TIMEOUT) {
			while (manager.backend.isSeekable() == null) delay(SEEKABLE_CHECK_INTERVAL)
			manager.backend.isSeekable()
		}
		val start = entry.streamOptions?.startTicks?.ticks ?: Duration.ZERO
		val target = early ?: start
		early = null
		if (seekable == false) {
			// Of a later file stream only a position after it counts
			if (start > Duration.ZERO) entry.missedStart = maxOf(start, entry.missedStart ?: Duration.ZERO)
			if (target > Duration.ZERO) onSeek(target, SeekKind.ABSOLUTE)
		}
	}

	override fun onSeek(to: Duration, kind: SeekKind): Boolean {
		val stream = manager.getService<MediaStreamService>()?.currentStream?.value ?: return false
		val entry = stream.queueEntry
		// The player may still be on the item before
		if (!entry.isVideoPlayback || entry.baseItem?.isLiveTvChannel == true || manager.queue.entry.value !== entry) return false

		val duration = state.positionInfo.duration.takeIf { it > Duration.ZERO } ?: entry.baseItem?.runTimeTicks?.ticks
		val seekable = manager.backend.isSeekable()
		val mayConvert = entry.streamOptions?.transcodePolicy != TranscodePolicy.NEVER
		val decision = decideSeek(to, kind, duration, seekable, stream.conversionMethod, mayConvert)
		Timber.i("Seeking to $to: $decision")

		when (decision) {
			is SeekDecision.Seek -> {
				if (seekable == null) early = decision.position
				streamRestartService.moveTo(entry, decision.position)
				manager.backend.seekTo(decision.position)
			}

			is SeekDecision.ReResolve -> {
				val file = stream.conversionMethod == MediaConversionMethod.None
				// The same file again would not be seekable either. Without permission to repack it the server has nothing else: it plays on
				streamRestartService.restart(entry, decision.position, keepOld = file) { options ->
					if (file) options.copy(enableDirectPlay = false) else options
				}
			}

			SeekDecision.Next -> manager.backend.endItem()
			SeekDecision.Stay -> Unit
		}
		return true
	}
}
