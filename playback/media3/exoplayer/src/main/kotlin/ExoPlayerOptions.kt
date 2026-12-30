package org.jellyfin.playback.media3.exoplayer

import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import kotlin.time.Duration

/**
 * Shared default data source: options built again without one keep the same factory, so a new playback session
 * does not rebuild the player for it (the factory is compared by identity, see [rebuildDecision]).
 */
internal val defaultDataSourceFactory: DataSource.Factory by lazy { DefaultHttpDataSource.Factory() }

data class ExoPlayerOptions(
	val preferFfmpeg: Boolean = false,
	val enableDebugLogging: Boolean = false,
	val enableLibass: Boolean = false,
	/**
	 * Data source for all requests. Compared by identity when a session starts: a supplier must return the same
	 * instance each time (for example a Koin single), a new instance rebuilds the player.
	 */
	val baseDataSourceFactory: DataSource.Factory = defaultDataSourceFactory,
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
	/** By how much the sound comes later than the picture, earlier when negative. Not for music, and not with [tunneling]. */
	val audioDelay: Duration = Duration.ZERO,
	/** Read whenever a player opens; null leaves the look to the player. */
	val subtitleLook: SubtitleLook? = null,
)

/** What a new playback session needs when its options differ from those of the running player. */
internal enum class RebuildDecision {
	/** Something the player is built with changed (buffer, FFmpeg, libass, data source): build a new player. */
	REBUILD,

	/** Only tunneling changed: set it on the track selector of the running player. */
	PARAMETERS,

	/** Nothing the player depends on changed (night mode, the delay of the sound and logging are applied without a new player). */
	NONE,
}

internal fun rebuildDecision(old: ExoPlayerOptions, new: ExoPlayerOptions): RebuildDecision = when {
	old.preferFfmpeg != new.preferFfmpeg -> RebuildDecision.REBUILD
	old.enableLibass != new.enableLibass -> RebuildDecision.REBUILD
	// Factories have no equality, a different instance means a different source (the default is one shared instance)
	old.baseDataSourceFactory !== new.baseDataSourceFactory -> RebuildDecision.REBUILD
	old.minBufferDuration != new.minBufferDuration -> RebuildDecision.REBUILD
	old.maxBufferDuration != new.maxBufferDuration -> RebuildDecision.REBUILD
	old.bufferForPlaybackDuration != new.bufferForPlaybackDuration -> RebuildDecision.REBUILD
	old.bufferForPlaybackAfterRebufferDuration != new.bufferForPlaybackAfterRebufferDuration -> RebuildDecision.REBUILD
	old.targetBufferBytes != new.targetBufferBytes -> RebuildDecision.REBUILD
	old.tunneling != new.tunneling -> RebuildDecision.PARAMETERS
	else -> RebuildDecision.NONE
}
