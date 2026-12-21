package org.jellyfin.androidtv.preference.constant

import android.app.ActivityManager
import android.content.Context
import androidx.core.content.getSystemService
import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

enum class BufferLength(
	override val nameRes: Int,
	val minBufferDuration: Duration? = null,
	val maxBufferDuration: Duration? = null,
	val bufferForPlaybackDuration: Duration? = null,
	val bufferForPlaybackAfterRebufferDuration: Duration? = null,
	/** Share of the app's heap the buffer may fill, null keeps the player's own size. */
	private val heapShare: Float? = null,
) : PreferenceEnum {
	/**
	 * Use default buffer durations.
	 */
	AUTO(R.string.playback_buffer_auto),

	/**
	 * Larger buffer, suitable for moderate or variable connections.
	 */
	@Suppress("MagicNumber")
	LARGE(
		nameRes = R.string.playback_buffer_large,
		minBufferDuration = 50.seconds,
		maxBufferDuration = 120.seconds,
		bufferForPlaybackDuration = 2500.milliseconds,
		bufferForPlaybackAfterRebufferDuration = 5.seconds,
		heapShare = 0.35f,
	),

	/**
	 * Maximum buffer, intended for slow or satellite connections.
	 */
	@Suppress("MagicNumber")
	EXTRA_LARGE(
		nameRes = R.string.playback_buffer_extra_large,
		minBufferDuration = 80.seconds,
		maxBufferDuration = 240.seconds,
		bufferForPlaybackDuration = 5.seconds,
		bufferForPlaybackAfterRebufferDuration = 10.seconds,
		heapShare = 0.5f,
	);

	/**
	 * Byte budget for the buffer. The player stops loading at its byte limit even before the durations
	 * above are reached (about 125 MiB for video, only ~12 s of a 4K remux), so the larger settings get a
	 * bigger budget where the heap allows it. Null keeps the player's own limit.
	 */
	fun targetBufferBytes(context: Context): Int? {
		val share = heapShare ?: return null
		// The app runs with largeHeap, the buffer lives in that heap
		val heapMb = context.getSystemService<ActivityManager>()?.largeMemoryClass ?: return null
		val bytes = (heapMb * 1024L * 1024L * share).toLong()
		return bytes.takeIf { it > PLAYER_DEFAULT_VIDEO_BYTES }?.coerceAtMost(MAX_BUFFER_BYTES)?.toInt()
	}

	private companion object {
		// Media3's DefaultLoadControl.DEFAULT_VIDEO_BUFFER_SIZE
		const val PLAYER_DEFAULT_VIDEO_BYTES = 2000L * 64 * 1024
		const val MAX_BUFFER_BYTES = 512L * 1024 * 1024
	}
}
