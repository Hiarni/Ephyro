package org.jellyfin.androidtv.ui.tv.details

import org.jellyfin.androidtv.ui.playback.transcodeReasonsFromUrl
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod

enum class FilePlaybackMethod {
	/** The device plays the file as it is. */
	DIRECT,

	/** Picture and sound stay as they are, the server only puts them into another container. */
	REPACKED,

	/** The server converts the picture, the sound or both. */
	CONVERTED,
	IMPOSSIBLE,
}

/** How this device would play a file, as the server decides it from what the device and the settings allow. */
data class FilePlayback(
	val method: FilePlaybackMethod,
	val videoConverted: Boolean = false,
	val audioConverted: Boolean = false,
	/** Why not [FilePlaybackMethod.DIRECT], in the server's words. */
	val reasons: List<String> = emptyList(),
	/** The user set transcoding to "Always", which parts are converted is up to the server. */
	val bySetting: Boolean = false,
) {
	companion object {
		/** [source] is the server's answer to the profile of this device, not the plain file. */
		fun of(
			source: MediaSourceInfo,
			reasons: List<String> = transcodeReasonsFromUrl(source.transcodingUrl),
			bySetting: Boolean = false,
		): FilePlayback {
			if (bySetting && source.transcodingUrl != null) return FilePlayback(FilePlaybackMethod.CONVERTED, bySetting = true)
			if (source.supportsDirectPlay) return FilePlayback(FilePlaybackMethod.DIRECT)
			if (source.transcodingUrl == null) return FilePlayback(FilePlaybackMethod.IMPOSSIBLE, reasons = reasons)
			val video = reasons.any(::convertsVideo) || source.burnsSubtitles
			val audio = reasons.any(::convertsAudio)
			return FilePlayback(
				method = if (video || audio) FilePlaybackMethod.CONVERTED else FilePlaybackMethod.REPACKED,
				videoConverted = video,
				audioConverted = audio,
				reasons = reasons,
			)
		}
	}
}

/** Subtitles the device can't show are drawn into the picture. */
private val MediaSourceInfo.burnsSubtitles: Boolean
	get() = mediaStreams.orEmpty().any {
		it.type == MediaStreamType.SUBTITLE && it.index == defaultSubtitleStreamIndex &&
			it.deliveryMethod == SubtitleDeliveryMethod.ENCODE
	}

private val videoReasons = setOf("RefFramesNotSupported", "AnamorphicVideoNotSupported", "InterlacedVideoNotSupported")

private fun convertsVideo(reason: String) =
	reason.startsWith("Video") || reason.startsWith("UnknownVideo") || reason in videoReasons || reason == "ContainerBitrateExceedsLimit"

/** A track that is not the first in its file is no reason to convert it: it only has to be taken out. */
private fun convertsAudio(reason: String) = reason.startsWith("Audio") || reason.startsWith("UnknownAudio")
