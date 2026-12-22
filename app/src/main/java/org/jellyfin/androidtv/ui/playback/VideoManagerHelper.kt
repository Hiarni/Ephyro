package org.jellyfin.androidtv.ui.playback

import android.media.audiofx.AudioEffect
import androidx.core.net.toUri
import org.jellyfin.playback.media3.exoplayer.audio.createAudioNightModeEffect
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

fun applyAudioNightmode(audioSessionId: Int) {
	Timber.i("Enabling audio night mode for session $audioSessionId")

	releaseAudioNightmode()

	// Same effect as the new player's audio pipeline
	audioEffect = runCatching { createAudioNightModeEffect(audioSessionId) }
		.onFailure { Timber.w(it, "Unable to enable audio night mode") }
		.getOrNull()
}

fun releaseAudioNightmode() {
	audioEffect?.release()
	audioEffect = null
}
