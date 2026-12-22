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
