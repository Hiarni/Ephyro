package org.jellyfin.playback.media3.exoplayer

import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import kotlin.time.Duration

data class ExoPlayerOptions(
	val preferFfmpeg: Boolean = false,
	val enableDebugLogging: Boolean = false,
	val enableLibass: Boolean = false,
	val baseDataSourceFactory: DataSource.Factory = DefaultHttpDataSource.Factory(),
	val minBufferDuration: Duration? = null,
	val maxBufferDuration: Duration? = null,
	val bufferForPlaybackDuration: Duration? = null,
	val bufferForPlaybackAfterRebufferDuration: Duration? = null,
	/** Byte limit of the buffer, null keeps the player's own (about 125 MiB for video). */
	val targetBufferBytes: Int? = null,
	/** Tunneled playback: picture and sound go to the TV chip together (fewer drops and drift on some devices). */
	val tunneling: Boolean = false,
	/** Night mode: quiet speech louder, loud parts quieter (video only, dynamics processing on the audio session). */
	val audioNightMode: Boolean = false,
)

/** What a new playback session needs when its options differ from those of the running player. */
internal enum class RebuildDecision {
	/** Something the player is built with changed (buffer, FFmpeg, libass, data source): build a new player. */
	REBUILD,

	/** Only tunneling changed: set it on the track selector of the running player. */
	PARAMETERS,

	/** Nothing the player depends on changed (night mode and logging are applied without a new player). */
	NONE,
}

internal fun rebuildDecision(old: ExoPlayerOptions, new: ExoPlayerOptions): RebuildDecision = when {
	old.preferFfmpeg != new.preferFfmpeg -> RebuildDecision.REBUILD
	old.enableLibass != new.enableLibass -> RebuildDecision.REBUILD
	// The factory is a single, a different instance means a different source
	old.baseDataSourceFactory !== new.baseDataSourceFactory -> RebuildDecision.REBUILD
	old.minBufferDuration != new.minBufferDuration -> RebuildDecision.REBUILD
	old.maxBufferDuration != new.maxBufferDuration -> RebuildDecision.REBUILD
	old.bufferForPlaybackDuration != new.bufferForPlaybackDuration -> RebuildDecision.REBUILD
	old.bufferForPlaybackAfterRebufferDuration != new.bufferForPlaybackAfterRebufferDuration -> RebuildDecision.REBUILD
	old.targetBufferBytes != new.targetBufferBytes -> RebuildDecision.REBUILD
	old.tunneling != new.tunneling -> RebuildDecision.PARAMETERS
	else -> RebuildDecision.NONE
}
