package org.jellyfin.androidtv.ui.playback

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.Equalizer
import androidx.core.net.toUri
import org.jellyfin.androidtv.util.AndroidVersion
import org.jellyfin.playback.media3.exoplayer.mapping.getFfmpegSubtitleMimeType
import org.jellyfin.sdk.model.api.MediaStream
import timber.log.Timber

/**
 * Return the media type for the codec found in this media stream. First tries to infer the media type from the streams delivery URL and
 * falls back to the original stream codec.
 */
fun getSubtitleMediaStreamCodec(stream: MediaStream): String {
	val codec = requireNotNull(stream.codec)
	val codecMediaType = getFfmpegSubtitleMimeType(codec, "").ifBlank { null }

	val urlSubtitleExtension = stream.deliveryUrl?.toUri()?.lastPathSegment?.split('.')?.last()
	val urlExtensionMediaType = urlSubtitleExtension?.let { getFfmpegSubtitleMimeType(it, "") }?.ifBlank { null }

	return urlExtensionMediaType ?: codecMediaType ?: urlSubtitleExtension ?: codec
}

private var audioEffect: AudioEffect? = null

// Night mode: quiet parts (speech) get louder, loud parts (explosions, music) quieter
private const val NIGHT_MODE_THRESHOLD_DB = -30f
private const val NIGHT_MODE_RATIO = 4f
private const val NIGHT_MODE_MAKEUP_GAIN_DB = 10f
private const val NIGHT_MODE_SPEECH_BOOST_DB = 3f
private const val NIGHT_MODE_LOWEST_CUTOFF_HZ = 150f
private const val NIGHT_MODE_HIGHEST_CUTOFF_HZ = 20_000f

/** Upper edge of band [index] out of [count], spread evenly on a logarithmic scale up to 20 kHz. */
internal fun nightModeBandCutoff(index: Int, count: Int): Float {
	val position = (index + 1).toFloat() / count
	return NIGHT_MODE_LOWEST_CUTOFF_HZ * Math.pow(
		(NIGHT_MODE_HIGHEST_CUTOFF_HZ / NIGHT_MODE_LOWEST_CUTOFF_HZ).toDouble(),
		position.toDouble()
	).toFloat()
}

/** Bands whose range lies in the speech range (roughly 300 Hz to 5 kHz) get a small lift. */
internal fun nightModeSpeechGain(lowerHz: Float, upperHz: Float): Float =
	if (upperHz > 300f && lowerHz < 5_000f) NIGHT_MODE_SPEECH_BOOST_DB else 0f

fun applyAudioNightmode(audioSessionId: Int) {
	Timber.i("Enabling audio night mode for session $audioSessionId")

	releaseAudioNightmode()

	audioEffect = runCatching {
		when {
			// Use dynamics processing on Android 9 (API 28) and newer
			AndroidVersion.isAtLeastP -> DynamicsProcessing(0, audioSessionId, null).apply {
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

			// Use more simple equalizer implementation on older versions (levels are in millibel)
			else -> Equalizer(0, audioSessionId).apply {
				for (band in 0 until numberOfBands) {
					val range = getBandFreqRange(band.toShort())
					// Frequencies are given in milliHertz
					val gainDb = nightModeSpeechGain(range[0] / 1000f, range[1] / 1000f)
					setBandLevel(band.toShort(), (gainDb * 100).toInt().toShort())
				}
				enabled = true
			}
		}
	}.onFailure { Timber.w(it, "Unable to enable audio night mode") }.getOrNull()
}

fun releaseAudioNightmode() {
	audioEffect?.release()
	audioEffect = null
}
