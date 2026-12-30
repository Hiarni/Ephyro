package org.jellyfin.androidtv.ui.player.video

import org.jellyfin.androidtv.ui.card.MediaInfoFormat
import org.jellyfin.playback.core.mediastream.MediaStreamAudioTrack
import org.jellyfin.playback.core.mediastream.MediaStreamTrack
import org.jellyfin.playback.core.mediastream.MediaStreamVideoTrack
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.VideoRangeType

/** What the diagnosis says about the picture and the sound that play, null for what there is none of. */
data class PlayedTracks(val picture: String?, val sound: String?) {
	companion object {
		/**
		 * [tracks] are those of the stream that plays, with the number [audio] of the one that is heard. [details] knows more
		 * about them, but was loaded with the title: a channel has none, and a subtitle downloaded since moved its numbers. The
		 * order of the tracks stays, so they are found by their place.
		 */
		fun of(tracks: Collection<MediaStreamTrack>, details: List<MediaStream>, audio: Int?): PlayedTracks {
			val video = tracks.firstNotNullOfOrNull { it as? MediaStreamVideoTrack }
			val sounds = tracks.filterIsInstance<MediaStreamAudioTrack>()
			val place = sounds.indexOfFirst { it.index == audio }.coerceAtLeast(0)
			return PlayedTracks(
				picture = video?.let { track -> picture(track, details.at(MediaStreamType.VIDEO, 0, track.codec)) },
				sound = sounds.getOrNull(place)?.let { track -> sound(track, details.at(MediaStreamType.AUDIO, place, track.codec)) },
			)
		}

		private fun List<MediaStream>.at(type: MediaStreamType, place: Int, codec: String): MediaStream? =
			filter { it.type == type && it.codec != null }.getOrNull(place)?.takeIf { it.codec.equals(codec, ignoreCase = true) }

		private fun picture(track: MediaStreamVideoTrack, details: MediaStream?) = listOfNotNull(
			MediaInfoFormat.videoCodec(track.codec),
			"${track.width}×${track.height}".takeIf { track.width > 0 && track.height > 0 },
			if (details != null) MediaInfoFormat.dynamicRange(details)
			else MediaInfoFormat.dynamicRange(VideoRangeType.entries.firstOrNull { it.name == track.videoRange }),
		).joinToString(" · ")

		private fun sound(track: MediaStreamAudioTrack, details: MediaStream?) = listOfNotNull(
			MediaInfoFormat.audioCodec(track.codec, details?.profile.orEmpty()),
			MediaInfoFormat.channels(track.channels, details?.channelLayout),
		).joinToString(" ")
	}
}
