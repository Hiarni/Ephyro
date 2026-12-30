package org.jellyfin.androidtv.ui.player.video

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.playback.rewrite.LiveTvPlayerService
import org.jellyfin.androidtv.ui.playback.rewrite.VideoQueueSupplier
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.mediastream.MediaStreamService
import org.jellyfin.playback.core.mediastream.isLiveChannel
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.jellyfin.mediasegment.MediaSegmentService
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.mediastream.StreamRestartService
import org.jellyfin.playback.jellyfin.track.TrackSelectionService
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.extensions.ticks
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.flow.emptyFlow
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.track.SUBTITLES_OFF

/** The speed of videos, kept until the app ends. Music and live TV always play at 1. */
object VideoSpeed {
	val choices = listOf(0.25f, 0.5f, 0.75f, 0.9f, 1f, 1.1f, 1.2f, 1.25f, 1.3f, 1.5f, 1.75f, 2f)
	var selected = 1f
}

/** The engine as the controls of the video player see it. Main thread only. */
@Stable
@Suppress("TooManyFunctions")
class PlayerSession(
	val playbackManager: PlaybackManager,
	private val userPreferences: UserPreferences,
	private val scope: CoroutineScope,
	private val onClose: () -> Unit,
	private val onLaunch: (UUID) -> Unit,
) : PlayerControlTarget {
	private val player get() = playbackManager.state
	private val queue get() = playbackManager.queue

	/** Until the video runs for the first time the player counts as paused, but nobody paused it. */
	private val started = MutableStateFlow(false)

	val entry: QueueEntry? get() = queue.entry.value
	val item: BaseItemDto? get() = queue.entry.value?.baseItem
	override val live: Boolean get() = queue.entry.value?.isLiveChannel == true
	override val paused: Boolean get() = isPaused(player.playState.value, player.buffering.value, started.value)
	override val ready: Boolean
		get() = queue.entry.value.let { it != null && playbackManager.getService<MediaStreamService>()?.currentStream?.value?.queueEntry === it }
	override val position: Duration get() = if (ready) player.positionInfo.active else Duration.ZERO
	override val duration: Duration
		get() = player.positionInfo.duration.takeIf { ready && it > Duration.ZERO }
			?: item?.runTimeTicks?.takeIf { !live && queue.entry.value != null }?.ticks
			?: Duration.ZERO
	val buffered: Duration get() = if (ready) player.positionInfo.buffer else Duration.ZERO
	override val stepBack: Duration get() = playbackManager.options.defaultRewindAmount()
	override val stepForward: Duration get() = playbackManager.options.defaultFastForwardAmount()

	/** Somebody paused the video; waiting for data is no pause. */
	val pausedChanges: Flow<Boolean> = combine(player.playState, player.buffering, started, ::isPaused).distinctUntilChanged()

	private fun isPaused(state: PlayState, buffering: Boolean, started: Boolean): Boolean {
		if (state == PlayState.PLAYING) this.started.value = true
		return started && state == PlayState.PAUSED && !buffering
	}

	/** Where the user paused. */
	private var pausedAt: Duration? = null

	override fun play() = when (player.playState.value) {
		PlayState.STOPPED, PlayState.ERROR -> player.play()
		PlayState.PLAYING -> player.unpause()
		PlayState.PAUSED -> {
			rewindAfterPause()
			player.unpause()
		}
	}

	/** A few seconds back, to find into the video again. Who chose another position in the meantime wants exactly that one. */
	private fun rewindAfterPause() {
		val from = pausedAt
		pausedAt = null
		val by = userPreferences[UserPreferences.playerPauseRewind].seconds
		if (by <= Duration.ZERO || from == null || live || !ready || (position - from).absoluteValue > SAME_POSITION) return
		// Going back in a file that has no index would need another stream
		if (playbackManager.backend.isSeekable() != true) return
		player.seek((position - by).coerceAtLeast(Duration.ZERO))
	}

	override fun pause() {
		// Also before the first picture
		started.value = true
		if (!paused) pausedAt = position
		player.pause()
	}

	override fun seekTo(position: Duration) {
		if (ready) player.seek(position)
	}
	override fun close() = onClose()

	val hasNext: Boolean get() = queue.entryIndex.value < queue.estimatedSize - 1
	val hasPrevious: Boolean get() = queue.entryIndex.value > 0

	override fun next() {
		if (hasNext) scope.launch { queue.next() }
	}

	override fun previous() {
		if (hasPrevious) scope.launch { queue.previous() }
	}

	/** What the queue plays after this, with its place in the queue. */
	val following: List<IndexedValue<BaseItemDto>>
		get() {
			val items = (queue.getSuppliers().singleOrNull() as? VideoQueueSupplier)?.items ?: return emptyList()
			return items.withIndex().drop(queue.entryIndex.value + 1).take(MAX_FOLLOWING)
		}

	fun playFromQueue(index: Int) {
		scope.launch { queue.setIndex(index, saveHistory = true) }
	}

	// Live TV

	val liveTv get() = playbackManager.getService<LiveTvPlayerService>()

	override fun changeChannel(up: Boolean) {
		scope.launch { if (up) liveTv?.channelUp() else liveTv?.channelDown() }
	}

	fun tune(channel: UUID) {
		// Not in the queue when the channels could not be loaded before: open it like any other
		scope.launch { if (liveTv?.switchTo(channel) != true) onLaunch(channel) }
	}

	fun previousChannel(channel: UUID?) {
		if (channel != null) tune(channel)
	}

	// Segments

	/** The part that is offered to be skipped. */
	var offeredSegment: MediaSegmentDto? = null

	/** The part the video is in, as long as skipping it is worth it. */
	val skippable: MediaSegmentDto?
		get() {
			val position = position
			if (live || !ready) return null
			return playbackManager.getService<MediaSegmentService>()?.skippableAt(position)
				?.takeIf { skipOfferTime(position, it.endTicks.ticks) > Duration.ZERO }
		}

	override fun skipSegment() {
		val segment = offeredSegment ?: skippable ?: return
		offeredSegment = null
		playbackManager.getService<MediaSegmentService>()?.skip(segment)
	}

	// Settings of the running video

	val tracks get() = playbackManager.getService<TrackSelectionService>()

	/** By how much the subtitles of this video come later. */
	var subtitleDelay by mutableStateOf(Duration.ZERO)
		private set

	/** The player has to draw them itself: those that are part of the picture come with it. */
	val canShiftSubtitles: Boolean
		get() {
			val stream = playbackManager.getService<MediaStreamService>()?.currentStream?.value ?: return false
			return ready && stream.burnedInSubtitleIndex == null && tracks?.tracks?.value?.selectedSubtitle != SUBTITLES_OFF
		}

	override fun shiftSubtitles(by: Duration) {
		playbackManager.backend.subtitleDelay = (playbackManager.backend.subtitleDelay + by).coerceIn(-MAX_SUBTITLE_DELAY, MAX_SUBTITLE_DELAY)
		readSubtitleDelay()
	}

	/** By how much the sound of every video on this device comes later than its picture. */
	var audioDelay by mutableStateOf(userPreferences[UserPreferences.audioDelay].milliseconds)
		private set

	/** Tunneled playback leaves the timing to the TV. */
	val canShiftAudio: Boolean
		get() = ready && !userPreferences[UserPreferences.tunnelingEnabled] && tracks?.tracks?.value?.audio?.isNotEmpty() == true

	override fun shiftAudio(by: Duration) {
		audioDelay = (audioDelay + by).coerceIn(-MAX_AUDIO_DELAY, MAX_AUDIO_DELAY)
		userPreferences[UserPreferences.audioDelay] = audioDelay.inWholeMilliseconds.toInt()
		playbackManager.backend.applyOptions()
	}

	/** Another stream took over, or none is left. Later than [entry]: until then the backend still plays the one before. */
	val streamChanges: Flow<*> get() = playbackManager.getService<MediaStreamService>()?.currentStream ?: emptyFlow<Unit>()

	/** Another video starts without a delay. */
	fun readSubtitleDelay() {
		subtitleDelay = playbackManager.backend.subtitleDelay
	}

	fun setSpeed(speed: Float) {
		VideoSpeed.selected = speed
		player.setSpeed(speed)
	}

	/** The new limit counts from now on, also for this video: the server is asked for another stream where it is. */
	fun setQuality(bitrate: String) {
		if (userPreferences[UserPreferences.maxBitrate] == bitrate) return
		userPreferences[UserPreferences.maxBitrate] = bitrate
		val entry = queue.entry.value ?: return
		playbackManager.getService<StreamRestartService>()?.restart(entry) { it }
	}

	fun toggleNightMode() {
		userPreferences[UserPreferences.audioNightMode] = !userPreferences[UserPreferences.audioNightMode]
		playbackManager.backend.applyOptions()
	}

	private companion object {
		const val MAX_FOLLOWING = 24
		val SAME_POSITION = 1.seconds
		val MAX_SUBTITLE_DELAY = 60.seconds
		val MAX_AUDIO_DELAY = 1.seconds
	}
}
