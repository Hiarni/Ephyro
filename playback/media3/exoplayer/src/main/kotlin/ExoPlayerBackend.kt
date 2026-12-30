package org.jellyfin.playback.media3.exoplayer

import android.app.ActivityManager
import android.content.Context
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.core.content.getSystemService
import androidx.core.view.children
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.util.EventLogger
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.ui.SubtitleView
import io.github.peerless2012.ass.media.AssHandler
import io.github.peerless2012.ass.media.factory.AssRenderersFactory
import io.github.peerless2012.ass.media.kt.withAssMkvSupport
import io.github.peerless2012.ass.media.parser.AssSubtitleParserFactory
import io.github.peerless2012.ass.media.type.AssRenderType
import io.github.peerless2012.ass.media.widget.AssSubtitleView
import org.jellyfin.playback.core.backend.BasePlayerBackend
import org.jellyfin.playback.core.backend.PlayerDiagnostics
import org.jellyfin.playback.core.backend.TrackSelectionResult
import org.jellyfin.playback.core.mediastream.MediaStreamAudioTrack
import org.jellyfin.playback.core.mediastream.MediaStreamSubtitleTrack
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.mediastream.mediaStream
import org.jellyfin.playback.core.mediastream.mediatype.MediaType
import org.jellyfin.playback.core.mediastream.mediatype.mediaType
import org.jellyfin.playback.core.mediastream.normalizationGain
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.model.PositionInfo
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.timedevent.TimedEvent
import org.jellyfin.playback.core.ui.PlayerSubtitleView
import org.jellyfin.playback.core.ui.PlayerSurfaceView
import timber.log.Timber
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

@OptIn(UnstableApi::class)
class ExoPlayerBackend(
	private val context: Context,
	private val optionsProvider: () -> ExoPlayerOptions,
) : BasePlayerBackend() {
	constructor(context: Context, exoPlayerOptions: ExoPlayerOptions) : this(context, { exoPlayerOptions })

	companion object {
		const val TS_SEARCH_BYTES_LM = TsExtractor.TS_PACKET_SIZE * 1800
		const val TS_SEARCH_BYTES_HM = TsExtractor.DEFAULT_TIMESTAMP_SEARCH_BYTES
		const val MEDIA_ITEM_COUNT_MAX = 10
	}

	/** One built ExoPlayer with everything that is bound to it. */
	private class PlayerInstance(
		val player: ExoPlayer,
		val trackSelector: DefaultTrackSelector,
		val playerListener: Player.Listener,
		val assHandler: AssHandler?,
		var eventLogger: EventLogger?,
	)

	private class PendingTracks(
		val audio: MediaStreamAudioTrack?,
		val subtitle: MediaStreamSubtitleTrack?,
		val onResult: (TrackSelectionResult) -> Unit,
	)

	private var currentStream: PlayableMediaStream? = null

	/** The stream that reached its end, or was ended by [endItem], so it does not end twice and skip an item. */
	private var endedStream: PlayableMediaStream? = null
	private var surfaceView: PlayerSurfaceView? = null
	private var subtitleContainer: PlayerSubtitleView? = null
	private var subtitleView: SubtitleView? = null
	private var cues: List<Cue> = emptyList()
	private val subtitleShift = SubtitleShift()
	private val audioShift = AudioShift()
	private val diagnostics = DiagnosticsCollector()
	private var subtitleBottom = SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION
	private val audioPipeline = ExoPlayerAudioPipeline()
	private var audioAttributeState = AudioAttributeState()
	private var timedEventState = TimedEventState()
	private var timedEvents: List<TimedEvent> = emptyList()
	private var lastKnownDuration: Duration? = null

	/** A choice of tracks that waits until the tracks of the current item are known. */
	private var pendingTracks: PendingTracks? = null

	/** Options of the running session, read again when the next session starts. */
	private var options: ExoPlayerOptions? = null

	/**
	 * False after construction and after [stop]: the next played item starts a new session. A preload from outside
	 * while no session runs belongs to a stopped one and is dropped.
	 */
	private var sessionActive = false

	/** The player is built on first use and again when a session starts with options it can't take over. */
	private var instance: PlayerInstance? = null

	private val exoPlayer: ExoPlayer get() = (instance ?: buildInstance(currentOptions())).player

	private fun currentOptions(): ExoPlayerOptions = options ?: optionsProvider().also { options = it }

	private fun buildInstance(options: ExoPlayerOptions): PlayerInstance {
		val assHandler = if (options.enableLibass) AssHandler(AssRenderType.OVERLAY_OPEN_GL) else null

		val dataSourceFactory = DefaultDataSource.Factory(
			context,
			options.baseDataSourceFactory,
		).setTransferListener(diagnostics)
		val extractorsFactory = DefaultExtractorsFactory().apply {
			val isLowRamDevice = context.getSystemService<ActivityManager>()?.isLowRamDevice == true
			setTsExtractorTimestampSearchBytes(
				when (isLowRamDevice) {
					true -> TS_SEARCH_BYTES_LM
					false -> TS_SEARCH_BYTES_HM
				}
			)
			setConstantBitrateSeekingEnabled(true)
			setConstantBitrateSeekingAlwaysEnabled(true)
		}

		val mediaSourceFactory = if (assHandler != null) {
			val assSubtitleParserFactory = AssSubtitleParserFactory(assHandler)
			val assExtractorsFactory = extractorsFactory.withAssMkvSupport(assSubtitleParserFactory, assHandler)
			DefaultMediaSourceFactory(dataSourceFactory, assExtractorsFactory).apply {
				setSubtitleParserFactory(assSubtitleParserFactory)
			}
		} else DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)

		val renderersFactory = object : DefaultRenderersFactory(context) {
			override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean): AudioSink? =
				super.buildAudioSink(context, enableFloatOutput, enableAudioOutputPlaybackParams)?.let { ShiftedAudioSink(it, audioShift) }
		}.apply {
			setEnableDecoderFallback(true)
			setExtensionRendererMode(
				when (options.preferFfmpeg) {
					true -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
					false -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
				}
			)
		}.let { renderersFactory ->
			if (assHandler != null) AssRenderersFactory(assHandler, renderersFactory)
			else renderersFactory
		}.let { shiftedRenderersFactory(it, subtitleShift) }

		val loadControl = DefaultLoadControl.Builder()
			.setBufferDurationsMs(
				options.minBufferDuration?.inWholeMilliseconds?.toInt() ?: DefaultLoadControl.DEFAULT_MIN_BUFFER_MS,
				options.maxBufferDuration?.inWholeMilliseconds?.toInt() ?: DefaultLoadControl.DEFAULT_MAX_BUFFER_MS,
				options.bufferForPlaybackDuration?.inWholeMilliseconds?.toInt() ?: DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_MS,
				options.bufferForPlaybackAfterRebufferDuration?.inWholeMilliseconds?.toInt()
					?: DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS,
			)
			.apply { options.targetBufferBytes?.let(::setTargetBufferBytes) }
			.build()

		val trackSelector = DefaultTrackSelector(context).apply {
			setParameters(buildUponParameters().apply {
				// The first video of a playlist, not one after the other: switching makes the server start over
				setForceHighestSupportedBitrate(true)
				setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true)
				setTunnelingEnabled(options.tunneling)
			})
		}

		val player = ExoPlayer.Builder(context)
			.setLoadControl(loadControl)
			.setRenderersFactory(renderersFactory)
			.setTrackSelector(trackSelector)
			.setMediaSourceFactory(mediaSourceFactory)
			.setPauseAtEndOfMediaItems(true)
			.build()

		val playerListener = PlayerListener(player)
		player.addListener(playerListener)
		player.addAnalyticsListener(diagnostics)

		val eventLogger = if (options.enableDebugLogging) EventLogger().also(player::addAnalyticsListener) else null

		assHandler?.init(player)

		val instance = PlayerInstance(player, trackSelector, playerListener, assHandler, eventLogger)
		this.instance = instance

		// Hand everything that outlives a player over to the new one
		audioAttributeState = AudioAttributeState()
		surfaceView?.let { player.setVideoSurfaceView(it.surface) }
		subtitleContainer?.let { attachSubtitleView(it, instance) }
		player.audioSessionId.takeIf { it != C.AUDIO_SESSION_ID_UNSET }?.let(audioPipeline::setAudioSessionId)
		timedEventState = TimedEventState()
		if (timedEvents.isNotEmpty()) timedEventState.setTimedEvents(player, timedEvents)

		return instance
	}

	private fun releaseInstance(instance: PlayerInstance) {
		// The subtitle view draws with the libass handler of this player
		detachSubtitleView()
		instance.player.removeListener(instance.playerListener)
		audioPipeline.release()
		instance.player.release()
		instance.assHandler?.let { assHandler ->
			runCatching { assHandler.release() }.onFailure { Timber.w(it, "Failed to release libass handler") }
		}
		if (this.instance === instance) this.instance = null
		lastKnownDuration = null
	}

	/**
	 * Start a session when none runs: read the options again and bring the running player in line with them. A player
	 * that isn't built yet is built with the new options on first use.
	 */
	private fun ensureSession() {
		if (sessionActive) return
		sessionActive = true

		val newOptions = runCatching(optionsProvider)
			.onFailure { Timber.w(it, "Unable to read player options, keeping the previous ones") }
			.getOrNull() ?: return
		val oldOptions = options
		options = newOptions

		val current = instance ?: return
		if (oldOptions == null) return

		when (rebuildDecision(oldOptions, newOptions)) {
			RebuildDecision.REBUILD -> {
				Timber.i("Player options changed, building a new player")
				// The new player takes over the speed and a seek made before the first item (the resume point)
				val speed = current.player.playbackParameters.speed
				val pendingSeek = pendingSeekPosition(current.player.currentTimeline.isEmpty, current.player.currentPosition)
				releaseInstance(current)
				val rebuilt = buildInstance(newOptions)
				if (speed != 1f) rebuilt.player.setPlaybackSpeed(speed)
				pendingSeek?.let(rebuilt.player::seekTo)
			}

			RebuildDecision.PARAMETERS -> {
				Timber.i("Tunneling changed to ${newOptions.tunneling}")
				current.trackSelector.setParameters(
					current.trackSelector.buildUponParameters().setTunnelingEnabled(newOptions.tunneling)
				)
				updateEventLogger(current, newOptions.enableDebugLogging)
			}

			RebuildDecision.NONE -> updateEventLogger(current, newOptions.enableDebugLogging)
		}
	}

	private fun updateEventLogger(instance: PlayerInstance, enabled: Boolean) {
		val eventLogger = instance.eventLogger
		if (enabled && eventLogger == null) {
			instance.eventLogger = EventLogger().also(instance.player::addAnalyticsListener)
		} else if (!enabled && eventLogger != null) {
			instance.player.removeAnalyticsListener(eventLogger)
			instance.eventLogger = null
		}
	}

	inner class PlayerListener(private val player: ExoPlayer) : Player.Listener {
		override fun onIsPlayingChanged(isPlaying: Boolean) {
			val state = when {
				isPlaying -> PlayState.PLAYING
				player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED -> PlayState.STOPPED
				else -> PlayState.PAUSED
			}
			// Known before the pause it causes and gone after it: nobody sees a pause that is none
			val buffering = isBuffering(player)
			if (buffering) listener?.onBufferingChange(true)
			reportPlayState(player, state)
			if (!buffering) listener?.onBufferingChange(false)
		}

		override fun onPlayerError(error: PlaybackException) {
			// Only the name: messages of the cause may carry a url with the access token
			Timber.e("Player error ${error.errorCodeName}")
			reportPlayState(player, PlayState.ERROR)
		}

		override fun onVideoSizeChanged(size: VideoSize) {
			if (size != VideoSize.UNKNOWN) {
				listener?.onVideoSizeChange(size.width, size.height, size.pixelWidthHeightRatio)
			}
		}

		override fun onCues(cueGroup: CueGroup) {
			cues = cueGroup.cues
			showCues()
		}

		override fun onPlaybackStateChanged(playbackState: Int) {
			onIsPlayingChanged(player.isPlaying)
		}

		override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
			val ended = reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM
			if (ended) endedStream = currentStream
			// Pausing while it buffers changes nothing else
			listener?.onBufferingChange(isBuffering(player))
			if (ended) {
				listener?.onMediaStreamEnd(requireNotNull(currentStream), player.currentPosition.milliseconds)
			}
		}

		override fun onAudioSessionIdChanged(audioSessionId: Int) {
			audioPipeline.setAudioSessionId(audioSessionId)
		}

		override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
			val queueEntry = mediaItem?.localConfiguration?.tag as? QueueEntry
			audioPipeline.normalizationGain = queueEntry?.normalizationGain
			audioPipeline.setItem(currentOptions().audioNightMode, queueEntry?.mediaType == MediaType.Video)
		}

		override fun onTracksChanged(tracks: Tracks) {
			applyPendingTracks()
		}

		override fun onTimelineChanged(timeline: Timeline, reason: Int) {
			val duration = player.duration.takeUnless { it == C.TIME_UNSET }?.milliseconds
			if (duration == lastKnownDuration) return
			timedEventState.onDurationChange(player, duration)
			lastKnownDuration = duration
		}

		override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
			timedEventState.onSeek(oldPosition.positionMs.milliseconds, newPosition.positionMs.milliseconds, lastKnownDuration ?: Duration.ZERO)
		}
	}

	override fun setSurfaceView(surfaceView: PlayerSurfaceView?) {
		val player = exoPlayer
		this.surfaceView = surfaceView
		player.setVideoSurfaceView(surfaceView?.surface)
	}

	override var subtitleDelay: Duration by subtitleShift::delay

	override fun setSubtitleView(surfaceView: PlayerSubtitleView?) {
		if (surfaceView != null) {
			val instance = instance ?: buildInstance(currentOptions())
			subtitleContainer = surfaceView
			attachSubtitleView(surfaceView, instance)
		} else {
			subtitleContainer = null
			detachSubtitleView()
		}
	}

	private fun attachSubtitleView(container: PlayerSubtitleView, instance: PlayerInstance) {
		if (subtitleView == null) {
			subtitleView = SubtitleView(container.context).apply {
				// Not that of the running session: the user may have changed it since
				val look = runCatching(optionsProvider).getOrNull()?.subtitleLook
				look?.let { apply(it, container.context) }
				subtitleBottom = look?.bottom ?: SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION
				instance.assHandler?.let { assHandler -> addView(AssSubtitleView(container.context, assHandler)) }
			}
		}

		container.addView(subtitleView)
		container.onFreeHeightChange = ::showCues
		showCues()
	}

	/** The subtitles, above what lies on the lower part of the picture. */
	private fun showCues() {
		val view = subtitleView ?: return
		val free = subtitleContainer?.freeHeight ?: 1f
		view.setBottomPaddingFraction(maxOf(subtitleBottom, 1f - free))
		view.setCues(cues.above(free))
		// The view of the styled ones places them by itself
		for (child in view.children) if (child is AssSubtitleView) child.translationY = (free - 1f) * view.height
	}

	private fun detachSubtitleView() {
		subtitleContainer?.onFreeHeightChange = null
		(subtitleView?.parent as? ViewGroup)?.removeView(subtitleView)
		subtitleView = null
	}

	override fun prepareItem(item: QueueEntry) {
		// Only playItem starts a session, a late preload of the previous one must not open the next
		if (!sessionActive) {
			Timber.i("Dropping preload of $item, no playback session is running")
			return
		}

		// Reaching the preload point again (seeking back and forth near the end) must not add it twice
		val stream = requireNotNull(item.mediaStream)
		if (findPreparedItem(stream) != null) return

		addMediaItem(item, stream)
	}

	private fun findPreparedItem(stream: PlayableMediaStream): Int? = (0 until exoPlayer.mediaItemCount).firstOrNull { index ->
		exoPlayer.getMediaItemAt(index).mediaId == stream.hashCode().toString()
	}

	/**
	 * Add [stream] to the end of the playlist. A running player loads it when its turn comes; an idle one (first item, or after
	 * an error) is prepared by [playItem] once it is on the right item.
	 */
	private fun addMediaItem(item: QueueEntry, stream: PlayableMediaStream) {
		val mediaItem = MediaItem.Builder().apply {
			setTag(item)
			setMediaId(stream.hashCode().toString())
			setUri(stream.url)
			setSubtitleConfigurations(stream.externalSubtitleConfigurations())
		}.build()

		// Remove any excessive items from the start
		while (exoPlayer.mediaItemCount > MEDIA_ITEM_COUNT_MAX - 1) exoPlayer.removeMediaItem(0)

		// Add new item to the end of the media item list
		exoPlayer.addMediaItem(mediaItem)
	}

	override fun playItem(item: QueueEntry) {
		ensureSession()

		val stream = requireNotNull(item.mediaStream)
		val previousStream = currentStream
		if (previousStream == stream) return

		if (previousStream != null) listener?.onMediaStreamReplaced(previousStream, exoPlayer.currentPosition.milliseconds)
		// Another stream of the same file keeps it
		if (previousStream?.queueEntry !== item) subtitleShift.delay = Duration.ZERO
		currentStream = stream
		endedStream = null
		resetTracks()

		var preparedItemIndex = findPreparedItem(stream)

		// Add the item now if it doesn't exist yet
		if (preparedItemIndex == null) {
			addMediaItem(item, stream)
			preparedItemIndex = exoPlayer.mediaItemCount - 1
		}

		// Seek to prepared media item
		when (preparedItemIndex) {
			exoPlayer.currentMediaItemIndex - 1 -> exoPlayer.seekToPreviousMediaItem()
			exoPlayer.currentMediaItemIndex + 1 -> exoPlayer.seekToNextMediaItem()
			exoPlayer.currentMediaItemIndex -> Unit
			else -> exoPlayer.seekTo(preparedItemIndex, 0)
		}

		// Timed events are bound to a position in the playlist: move them to this item, also when only its stream was replaced
		lastKnownDuration = exoPlayer.duration.takeUnless { it == C.TIME_UNSET }?.milliseconds
		timedEventState.rebind(exoPlayer, lastKnownDuration)

		// Idle before the first item and after an error. Only now, so the item that failed is not loaded again
		if (exoPlayer.playbackState == Player.STATE_IDLE) exoPlayer.prepare()

		// Update audio attributes
		val contentType = when (item.mediaType) {
			MediaType.Video -> C.AUDIO_CONTENT_TYPE_MOVIE
			MediaType.Audio -> C.AUDIO_CONTENT_TYPE_MUSIC
			MediaType.Unknown -> C.AUDIO_CONTENT_TYPE_UNKNOWN
		}

		audioAttributeState.updateAudioAttributes(
			builder = {
				setContentType(contentType)
				setUsage(C.USAGE_MEDIA)
			},
			onChange = { audioAttributes ->
				exoPlayer.setAudioAttributes(audioAttributes, true)
			}
		)

		// The sound chip on its own saves power with music. With video some devices lose the sound or its timing
		updateTrackSelection {
			setAudioOffloadPreferences(
				TrackSelectionParameters.AudioOffloadPreferences.Builder()
					.setAudioOffloadMode(
						if (item.mediaType == MediaType.Audio) TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
						else TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
					)
					.build()
			)
		}

		// Night mode and the delay only for video, music stays as it is
		audioPipeline.setItem(currentOptions().audioNightMode, item.mediaType == MediaType.Video)
		shiftAudio(currentOptions(), item)
		if (previousStream?.queueEntry !== item) diagnostics.startItem()

		// Enjoy!
		Timber.i("Playing ${item.mediaStream?.url?.let(::urlForLog)}")
		exoPlayer.play()
	}

	override fun play() {
		endedStream = null
		// If the item has ended, revert first so the item will start over again
		if (exoPlayer.playbackState == Player.STATE_ENDED) exoPlayer.seekTo(0)
		// After an error the player is idle and playing alone does nothing: load the item again, it goes on where it stopped
		else if (exoPlayer.playbackState == Player.STATE_IDLE && exoPlayer.mediaItemCount > 0) exoPlayer.prepare()
		exoPlayer.play()
	}

	override fun pause() {
		exoPlayer.pause()
	}

	override fun stop() {
		instance?.player?.let { player ->
			player.stop()
			// Start the next session with an empty playlist, so playItem never finds or seeks into an item of this one
			player.clearMediaItems()
			// Nothing plays while it is on
			player.isScrubbingModeEnabled = false
		}
		currentStream = null
		endedStream = null
		pendingTracks = null
		subtitleShift.delay = Duration.ZERO
		audioPipeline.stop()
		// The next item reads the options again
		sessionActive = false
	}

	override fun seekTo(position: Duration) {
		if (!exoPlayer.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) || !exoPlayer.isCurrentMediaItemSeekable) {
			Timber.w("Trying to seek but ExoPlayer doesn't support it for the current item")
		}

		endedStream = null
		exoPlayer.seekTo(position.inWholeMilliseconds)
	}

	override fun isSeekable(): Boolean? {
		val player = instance?.player ?: return null
		val timeline = player.currentTimeline
		// Until the item is loaded a placeholder stands in for it, which never is seekable
		if (timeline.isEmpty || timeline.getWindow(player.currentMediaItemIndex, Timeline.Window()).isPlaceholder) return null
		return player.isCurrentMediaItemSeekable
	}

	override fun endItem() {
		val stream = currentStream ?: return
		if (endedStream === stream) return
		endedStream = stream

		exoPlayer.pause()
		listener?.onMediaStreamEnd(stream, lastKnownDuration ?: exoPlayer.currentPosition.milliseconds)
	}

	override fun setScrubbing(scrubbing: Boolean) {
		exoPlayer.isScrubbingModeEnabled = scrubbing
	}

	override fun setSpeed(speed: Float) {
		if (!exoPlayer.isCommandAvailable(Player.COMMAND_SET_SPEED_AND_PITCH)) {
			Timber.w("Trying to change speed but ExoPlayer doesn't support it for the current item")
		}

		exoPlayer.setPlaybackSpeed(speed)
	}

	/** The player chooses by itself again. A choice is bound to the item: another one can have tracks that look the same. */
	private fun resetTracks() {
		pendingTracks = null
		updateTrackSelection {
			clearOverridesOfType(C.TRACK_TYPE_AUDIO)
			clearOverridesOfType(C.TRACK_TYPE_TEXT)
			setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
		}
	}

	private fun updateTrackSelection(change: DefaultTrackSelector.Parameters.Builder.() -> Unit) {
		val trackSelector = (instance ?: buildInstance(currentOptions())).trackSelector
		trackSelector.setParameters(trackSelector.buildUponParameters().apply(change))
	}

	override fun selectTracks(
		audio: MediaStreamAudioTrack?,
		subtitle: MediaStreamSubtitleTrack?,
		onResult: (TrackSelectionResult) -> Unit,
	) {
		if (currentStream == null) return

		pendingTracks = PendingTracks(audio, subtitle, onResult)
		// No subtitles the user did not ask for until the choice is applied
		if (exoPlayer.currentTracks.isEmpty) updateTrackSelection { setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true) }
		else applyPendingTracks()
	}

	private fun applyPendingTracks() {
		val pending = pendingTracks ?: return
		val groups = exoPlayer.currentTracks.groups
		if (groups.isEmpty()) return
		// Before the change: it can report changed tracks again
		pendingTracks = null

		val candidates = groups.map { group -> group.toCandidate() }
		val audioGroup = pending.audio?.let { track -> findAudioGroup(candidates, track) }?.let(groups::get)
		val subtitleGroup = pending.subtitle?.let { track -> findSubtitleGroup(candidates, track) }?.let(groups::get)
		Timber.i("Selecting audio ${pending.audio?.index}: ${audioGroup != null}")
		Timber.i("Selecting subtitles ${pending.subtitle?.index}: ${subtitleGroup != null}")

		updateTrackSelection {
			clearOverridesOfType(C.TRACK_TYPE_AUDIO)
			if (audioGroup != null) addOverride(TrackSelectionOverride(audioGroup.mediaTrackGroup, 0))

			clearOverridesOfType(C.TRACK_TYPE_TEXT)
			if (subtitleGroup != null) addOverride(TrackSelectionOverride(subtitleGroup.mediaTrackGroup, 0))
			setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subtitleGroup == null)
		}

		pending.onResult(
			TrackSelectionResult(
				audioSelected = pending.audio == null || audioGroup != null,
				subtitleSelected = pending.subtitle == null || subtitleGroup != null,
			)
		)
	}

	override fun getPositionInfo(): PositionInfo = PositionInfo(
		active = exoPlayer.currentPosition.milliseconds,
		buffer = exoPlayer.bufferedPosition.milliseconds,
		duration = lastKnownDuration ?: Duration.ZERO,
	)

	override fun setTimedEvents(timedEvents: List<TimedEvent>) {
		// Get the player first: building it hands the stored events to a new timed event state
		val player = exoPlayer
		this.timedEvents = timedEvents
		timedEventState.setTimedEvents(player, timedEvents)
	}

	/** Also at the end of an item: the queue goes on or stops, nobody paused. */
	private fun isBuffering(player: ExoPlayer): Boolean {
		val ended = endedStream != null && endedStream === currentStream && player.playbackState != Player.STATE_IDLE
		return ended || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
	}

	override fun applyOptions() {
		val current = options ?: return
		val changed = runCatching(optionsProvider).getOrNull() ?: return
		options = current.copy(audioNightMode = changed.audioNightMode, audioDelay = changed.audioDelay)
		val entry = instance?.player?.currentMediaItem?.localConfiguration?.tag as? QueueEntry ?: return
		audioPipeline.setItem(changed.audioNightMode, entry.mediaType == MediaType.Video)
		shiftAudio(changed, entry)
	}

	private fun shiftAudio(options: ExoPlayerOptions, entry: QueueEntry) {
		audioShift.delay = if (entry.mediaType == MediaType.Video && !options.tunneling) options.audioDelay else Duration.ZERO
	}

	override fun getDiagnostics(): PlayerDiagnostics? =
		instance?.player?.takeIf { currentStream != null }?.let(diagnostics::read)

	private fun reportPlayState(player: ExoPlayer, state: PlayState) {
		val entry = player.currentMediaItem?.localConfiguration?.tag as? QueueEntry
		val stream = entry?.mediaStream
		val position = stream?.let { player.currentPosition.milliseconds }
		listener?.onPlayStateChange(state, stream, position)
	}
}

/**
 * Position of a seek made on a player without items (ExoPlayer keeps it for the first item that is added), or null
 * when there is none to carry over to a rebuilt player.
 */
internal fun pendingSeekPosition(timelineEmpty: Boolean, positionMs: Long): Long? =
	positionMs.takeIf { timelineEmpty && it > 0 }
