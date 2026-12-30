package org.jellyfin.playback.media3.exoplayer

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import org.jellyfin.playback.core.backend.PlayerDiagnostics
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.milliseconds

/** Remembers what the player only tells once, for [read]. */
@OptIn(UnstableApi::class)
internal class DiagnosticsCollector : AnalyticsListener, TransferListener {
	// The player loads on threads of its own
	private val loadedBytes = AtomicLong()
	private var videoDecoder: String? = null
	private var audioPassthrough: Boolean? = null
	private var audioGaps = 0

	override fun onVideoDecoderInitialized(
		eventTime: AnalyticsListener.EventTime,
		decoderName: String,
		initializedTimestampMs: Long,
		initializationDurationMs: Long,
	) {
		videoDecoder = decoderName
	}

	override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) {
		audioPassthrough = !Util.isEncodingLinearPcm(audioTrackConfig.encoding)
	}

	override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
		audioGaps++
	}

	override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
	override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
	override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit

	override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
		loadedBytes.addAndGet(bytesTransferred.toLong())
	}

	/** Another item: its own decoder and sound follow, or the ones before go on. */
	fun startItem() {
		audioGaps = 0
	}

	fun read(player: ExoPlayer): PlayerDiagnostics {
		// The player writes the counters on its own thread
		val counters = player.videoDecoderCounters?.apply { ensureUpdated() }
		return PlayerDiagnostics(
			shownFrames = counters?.renderedOutputBufferCount ?: 0,
			droppedFrames = counters?.droppedBufferCount ?: 0,
			audioGaps = audioGaps,
			buffered = player.totalBufferedDuration.milliseconds,
			loadedBytes = loadedBytes.get(),
			frameRate = player.videoFormat?.frameRate?.takeIf { it != Format.NO_VALUE.toFloat() && it > 0 },
			videoDecoder = videoDecoder.takeIf { player.videoFormat != null },
			audioPassthrough = audioPassthrough.takeIf { player.audioFormat != null },
		)
	}
}
