package org.jellyfin.playback.media3.exoplayer.audio

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.media3.common.C
import timber.log.Timber

// Night mode: quiet parts (speech) get louder, loud parts (explosions, music) quieter
private const val NIGHT_MODE_THRESHOLD_DB = -30f
private const val NIGHT_MODE_RATIO = 4f
private const val NIGHT_MODE_MAKEUP_GAIN_DB = 10f
private const val NIGHT_MODE_SPEECH_BOOST_DB = 3f
private const val NIGHT_MODE_LOWEST_CUTOFF_HZ = 150f
private const val NIGHT_MODE_HIGHEST_CUTOFF_HZ = 20_000f

/** Upper edge of band [index] out of [count], spread evenly on a logarithmic scale up to 20 kHz. */
fun nightModeBandCutoff(index: Int, count: Int): Float {
	val position = (index + 1).toFloat() / count
	return NIGHT_MODE_LOWEST_CUTOFF_HZ * Math.pow(
		(NIGHT_MODE_HIGHEST_CUTOFF_HZ / NIGHT_MODE_LOWEST_CUTOFF_HZ).toDouble(),
		position.toDouble()
	).toFloat()
}

/** Bands whose range lies in the speech range (roughly 300 Hz to 5 kHz) get a small lift. */
fun nightModeSpeechGain(lowerHz: Float, upperHz: Float): Float =
	if (upperHz > 300f && lowerHz < 5_000f) NIGHT_MODE_SPEECH_BOOST_DB else 0f

/**
 * Create and enable the night mode effect on [audioSessionId]: dynamics processing on Android 9 (API 28) and newer, a
 * simple equalizer that only lifts speech before. Throws when the platform refuses the effect; the caller owns the
 * effect and releases it.
 */
fun createAudioNightModeEffect(audioSessionId: Int): AudioEffect = when {
	Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> createNightModeDynamicsProcessing(audioSessionId)
	else -> createNightModeEqualizer(audioSessionId)
}

@RequiresApi(Build.VERSION_CODES.P)
private fun createNightModeDynamicsProcessing(audioSessionId: Int) = DynamicsProcessing(0, audioSessionId, null).apply {
	// The default configuration decides how many bands each stage has, so fill exactly those
	val config = config

	if (config.isPreEqInUse) {
		val count = config.preEqBandCount
		setPreEqAllChannelsTo(DynamicsProcessing.Eq(true, true, count).apply {
			for (index in 0 until count) getBand(index).apply {
				cutoffFrequency = nightModeBandCutoff(index, count)
				val lower = if (index == 0) 0f else nightModeBandCutoff(index - 1, count)
				gain = nightModeSpeechGain(lower, cutoffFrequency)
			}
		})
	}

	if (config.isMbcInUse) {
		val count = config.mbcBandCount
		setMbcAllChannelsTo(DynamicsProcessing.Mbc(true, true, count).apply {
			for (index in 0 until count) getBand(index).apply {
				cutoffFrequency = nightModeBandCutoff(index, count)
				attackTime = 20f
				releaseTime = 300f
				ratio = NIGHT_MODE_RATIO
				threshold = NIGHT_MODE_THRESHOLD_DB
				kneeWidth = 6f
				noiseGateThreshold = -90f
				expanderRatio = 1f
				preGain = 0f
				postGain = NIGHT_MODE_MAKEUP_GAIN_DB
			}
		})
	}

	// Safety net, so the made up gain never clips
	if (config.isLimiterInUse) {
		setLimiterAllChannelsTo(DynamicsProcessing.Limiter(true, true, 1, 1f, 60f, 10f, -2f, 0f))
	}

	enabled = true
}

// Levels of the equalizer are in millibel
private fun createNightModeEqualizer(audioSessionId: Int) = Equalizer(0, audioSessionId).apply {
	for (band in 0 until numberOfBands) {
		val range = getBandFreqRange(band.toShort())
		// Frequencies are given in milliHertz
		val gainDb = nightModeSpeechGain(range[0] / 1000f, range[1] / 1000f)
		setBandLevel(band.toShort(), (gainDb * 100).toInt().toShort())
	}
	enabled = true
}

/** A running night mode effect. */
fun interface NightModeEffect {
	fun release()
}

/** Creates the night mode effect for an audio session; may throw when the platform refuses it. */
fun interface NightModeEffectFactory {
	fun create(audioSessionId: Int): NightModeEffect
}

/** The real platform effect from [createAudioNightModeEffect]. */
object PlatformNightModeEffectFactory : NightModeEffectFactory {
	override fun create(audioSessionId: Int): NightModeEffect {
		val effect = createAudioNightModeEffect(audioSessionId)
		return NightModeEffect { effect.release() }
	}
}

/**
 * Keeps at most one night mode effect on the player's audio session. The effect runs only while night mode is on for
 * the session and the current item is a video. It is released when the audio session changes, on stop and on release.
 * Errors of the factory or of a release are logged and swallowed, playback goes on without the effect.
 */
class AudioNightMode(
	private val factory: NightModeEffectFactory = PlatformNightModeEffectFactory,
) {
	private var audioSessionId: Int? = null
	private var wanted = false
	private var effect: NightModeEffect? = null

	/** Session the effect was made for (also after a failed attempt, so it is not retried for the same state). */
	private var effectAudioSessionId: Int? = null

	/** Whether an effect is running right now. */
	val isActive: Boolean get() = effect != null

	/** The player's audio session changed. */
	fun setAudioSessionId(audioSessionId: Int) {
		this.audioSessionId = audioSessionId.takeIf { it != C.AUDIO_SESSION_ID_UNSET }
		update()
	}

	/** An item became current: [enabled] is the option of the session, [isVideo] the type of the item. */
	fun setItem(enabled: Boolean, isVideo: Boolean) {
		wanted = enabled && isVideo
		update()
	}

	/** Playback stopped: the effect goes, the audio session is kept for the next item. */
	fun stop() {
		wanted = false
		update()
	}

	/** The player is released: the effect goes and the audio session is forgotten. */
	fun release() {
		audioSessionId = null
		wanted = false
		update()
	}

	private fun update() {
		val target = audioSessionId?.takeIf { wanted }
		if (target == effectAudioSessionId) return

		effect?.let { current ->
			runCatching { current.release() }.onFailure { Timber.w(it, "Unable to release audio night mode") }
		}
		effect = null
		effectAudioSessionId = target

		if (target != null) {
			Timber.i("Enabling audio night mode for session $target")
			effect = runCatching { factory.create(target) }
				.onFailure { Timber.w(it, "Unable to enable audio night mode") }
				.getOrNull()
		}
	}
}
