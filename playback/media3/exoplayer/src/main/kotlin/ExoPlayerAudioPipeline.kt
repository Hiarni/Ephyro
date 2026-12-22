package org.jellyfin.playback.media3.exoplayer

import android.media.audiofx.LoudnessEnhancer
import org.jellyfin.playback.media3.exoplayer.audio.AudioNightMode
import org.jellyfin.playback.media3.exoplayer.audio.NightModeEffectFactory
import org.jellyfin.playback.media3.exoplayer.audio.PlatformNightModeEffectFactory
import timber.log.Timber

class ExoPlayerAudioPipeline(
	nightModeEffectFactory: NightModeEffectFactory = PlatformNightModeEffectFactory,
) {
	private val nightMode = AudioNightMode(nightModeEffectFactory)
	private var audioSessionId: Int? = null
	private var loudnessEnhancer: LoudnessEnhancer? = null
	var normalizationGain: Float? = null
		set(value) {
			Timber.d("Normalization gain changed to $value")
			field = value
			applyGain()
		}

	fun setAudioSessionId(audioSessionId: Int) {
		// The same session can be reported twice (by the player and after building it), the effects stay
		if (audioSessionId == this.audioSessionId) return
		this.audioSessionId = audioSessionId
		Timber.d("Audio session id changed to $audioSessionId")

		// Re-create loudness enhancer for normalization gain
		loudnessEnhancer?.release()
		loudnessEnhancer = runCatching { LoudnessEnhancer(audioSessionId) }
			.onFailure { Timber.w(it, "Failed to create LoudnessEnhancer") }
			.getOrNull()

		// Re-apply current normalization gain
		applyGain()

		// Move the night mode effect to the new session
		nightMode.setAudioSessionId(audioSessionId)
	}

	/** An item became current: night mode runs when [nightModeEnabled] for the session and the item [isVideo]. */
	fun setItem(nightModeEnabled: Boolean, isVideo: Boolean) {
		nightMode.setItem(nightModeEnabled, isVideo)
	}

	/** Playback stopped: the night mode effect goes until the next item. */
	fun stop() {
		nightMode.stop()
	}

	/** The player is released: every effect on its audio session goes. */
	fun release() {
		nightMode.release()
		loudnessEnhancer?.release()
		loudnessEnhancer = null
		audioSessionId = null
	}

	private fun applyGain() {
		if (loudnessEnhancer == null) {
			Timber.d("LoudnessEnhancer is not initialized")
			return
		}

		val targetGain = normalizationGain
			// Convert to millibels
			?.times(100f)
			// Round to integer
			?.toInt()
			// Ignore if zero (so the enhancer will be disabled)
			?.takeIf { it != 0 }

		Timber.d("Applying gain (targetGain=$targetGain)")
		runCatching {
			loudnessEnhancer?.setTargetGain(targetGain ?: 0)
		}.onSuccess {
			loudnessEnhancer?.setEnabled(targetGain != null)
		}.onFailure { error ->
			Timber.e(error, "Failed to apply gain of $targetGain")
			loudnessEnhancer?.setEnabled(false)
		}
	}
}
