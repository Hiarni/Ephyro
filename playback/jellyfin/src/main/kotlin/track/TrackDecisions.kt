package org.jellyfin.playback.jellyfin.track

import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamAudioTrack
import org.jellyfin.playback.core.mediastream.MediaStreamSubtitleTrack
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.mediastream.SubtitleDelivery

/** Track index for "no subtitles", like the server uses it. */
const val SUBTITLES_OFF = -1

/**
 * Index of the audio track to play: the one chosen for this item ([requested]), otherwise the first one in the language chosen
 * last ([language]), the server's default, or the first one. Null without audio tracks. Of several in the language the one like the
 * chosen one ([trait]) is preferred. A chosen track without a language is only found by its title.
 */
fun chooseAudioTrack(
	tracks: List<MediaStreamAudioTrack>,
	requested: Int?,
	language: String?,
	serverDefault: Int?,
	trait: TrackTrait? = null,
): Int? = null
	?: tracks.firstOrNull { it.index == requested }?.index
	?: tracks.filter { it.language.orEmpty() == language.orEmpty() }
		.let { same -> same.firstOrNull { it.title.isLike(trait) } ?: same.firstOrNull().takeUnless { language.isNullOrEmpty() } }?.index
	?: tracks.firstOrNull { it.index == serverDefault }?.index
	?: tracks.firstOrNull()?.index

/**
 * Index of the subtitle track to show, or [SUBTITLES_OFF]. The one chosen for this item ([requested]) comes first. Otherwise the
 * [language] chosen last decides: empty keeps subtitles off, and one this item does not have too; within the language the server's
 * tracks like the chosen one ([trait]) come first: with its title, or else as forced or full as it. Among those the server's default
 * is preferred, then the first. Without a language only a track with the title of the chosen one is shown, or the server's default.
 */
fun chooseSubtitleTrack(
	tracks: List<MediaStreamSubtitleTrack>,
	requested: Int?,
	language: String?,
	serverDefault: Int?,
	trait: TrackTrait? = null,
): Int {
	if (requested != null) return tracks.firstOrNull { it.index == requested }?.index ?: SUBTITLES_OFF

	val candidates = when {
		language == null -> tracks.filter { it.language.isNullOrEmpty() && it.title.isLike(trait) }
			.ifEmpty { tracks.filter { it.index == serverDefault } }
		language.isEmpty() -> emptyList()
		else -> tracks.filter { it.language == language }.let { same ->
			same.filter { it.title.isLike(trait) }
				.ifEmpty { same.filter { trait != null && it.isForced == trait.forced } }
				.ifEmpty { same }
		}
	}
	return (candidates.firstOrNull { it.index == serverDefault } ?: candidates.firstOrNull())?.index ?: SUBTITLES_OFF
}

private fun String?.isLike(trait: TrackTrait?) = !isNullOrBlank() && this == trait?.title

/** How a chosen track gets on the screen or the speakers. */
enum class TrackAction {
	/** The player switches by itself, playback goes on. */
	IN_PLACE,

	/** The server has to prepare another stream. */
	RE_RESOLVE,

	/** Like [RE_RESOLVE], the subtitles become part of the picture. */
	BURN_IN,

	/** The track can't be played: subtitles are turned off, the audio stays as it is. */
	UNAVAILABLE,
}

/** Audio: a converted stream has only the track it was made for, the original file all but those in a separate file. */
fun audioAction(track: MediaStreamAudioTrack, stream: PlayableMediaStream, canTranscode: Boolean): TrackAction {
	val inStream = when (stream.conversionMethod) {
		MediaConversionMethod.None -> track.containerIndex != null
		else -> track.index == stream.audioIndex
	}

	return when {
		inStream -> TrackAction.IN_PLACE
		canTranscode -> TrackAction.RE_RESOLVE
		else -> TrackAction.UNAVAILABLE
	}
}

/**
 * Subtitles, null turns them off:
 * - Subtitles in the picture only go away, or change, with a new stream.
 * - The server draws those the player can't show, and with [burnIn] (setting) all of them while it transcodes. When it was asked to
 *   and did not, asking again changes nothing.
 * - Everything else the player switches by itself.
 */
fun subtitleAction(
	track: MediaStreamSubtitleTrack?,
	stream: PlayableMediaStream,
	burnIn: Boolean,
	canTranscode: Boolean,
): TrackAction = when {
	track?.index == stream.burnedInSubtitleIndex -> TrackAction.IN_PLACE
	stream.burnedInSubtitleIndex != null -> TrackAction.RE_RESOLVE
	track == null -> TrackAction.IN_PLACE
	track.delivery == SubtitleDelivery.BurnIn || (burnIn && stream.conversionMethod == MediaConversionMethod.Transcode) -> when {
		canTranscode && track.index != stream.subtitleIndex -> TrackAction.BURN_IN
		else -> TrackAction.UNAVAILABLE
	}

	track.delivery == SubtitleDelivery.None -> TrackAction.UNAVAILABLE
	else -> TrackAction.IN_PLACE
}
