package org.jellyfin.playback.media3.exoplayer

import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import org.jellyfin.playback.core.mediastream.MediaStreamAudioTrack
import org.jellyfin.playback.core.mediastream.MediaStreamSubtitleTrack
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.mediastream.SubtitleDelivery
import org.jellyfin.playback.media3.exoplayer.mapping.getSubtitleFileMimeType

private const val EXTERNAL_SUBTITLE_ID = "JF_EXTERNAL"

/** What finding a track needs to know of one of the player's track groups. */
internal data class TrackGroupCandidate(
	val type: @C.TrackType Int,
	/** Id of the group: its number in the file, behind the number of the file ("0:2") when separate subtitle files are added. */
	val id: String,
	/** Id of each format in the group. */
	val formatIds: List<String?>,
	/** Whether the player can play the first track. */
	val supported: Boolean = true,
)

@OptIn(UnstableApi::class)
internal fun Tracks.Group.toCandidate() = TrackGroupCandidate(
	type = type,
	id = mediaTrackGroup.id,
	formatIds = List(length) { index -> getTrackFormat(index).id },
	supported = isTrackSupported(0),
)

/** Index of the group with [track], or null when the player has none it can play (the server has to help then). */
internal fun findAudioGroup(groups: List<TrackGroupCandidate>, track: MediaStreamAudioTrack): Int? {
	val containerIndex = track.containerIndex ?: return null

	return groups
		.indexOfFirst { group -> group.type == C.TRACK_TYPE_AUDIO && group.id.containerIndex == containerIndex }
		.takeIf { it != -1 && groups[it].supported }
}

private val String.containerIndex: Int?
	get() = (if (contains(':')) split(':')[1] else this).toIntOrNull()

/** Index of the group with [track], or null when the player has none. */
internal fun findSubtitleGroup(groups: List<TrackGroupCandidate>, track: MediaStreamSubtitleTrack): Int? {
	val group = when (val delivery = track.delivery) {
		// ExoPlayer puts the number of the file in front of the id, so only the end counts
		is SubtitleDelivery.External -> groups.firstOrNull { group ->
			group.formatIds.singleOrNull()?.endsWith(":$EXTERNAL_SUBTITLE_ID:${track.index}") == true
		}

		// Embedded tracks have no reliable id: they are counted, without the files added by us
		is SubtitleDelivery.Embedded -> groups
			.filter { group -> group.type == C.TRACK_TYPE_TEXT }
			.filterNot { group -> group.formatIds.singleOrNull()?.contains("$EXTERNAL_SUBTITLE_ID:") == true }
			.getOrNull(delivery.position)

		SubtitleDelivery.BurnIn,
		SubtitleDelivery.None -> null
	}

	return groups.indexOfFirst { it === group }.takeIf { it != -1 }
}

/** The separate subtitle files of this stream, for the media item. */
internal fun PlayableMediaStream.externalSubtitleConfigurations(): List<MediaItem.SubtitleConfiguration> = tracks
	.filterIsInstance<MediaStreamSubtitleTrack>()
	.mapNotNull { track ->
		val delivery = track.delivery as? SubtitleDelivery.External ?: return@mapNotNull null

		MediaItem.SubtitleConfiguration.Builder(delivery.url.toUri())
			.setId("$EXTERNAL_SUBTITLE_ID:${track.index}")
			.setMimeType(getSubtitleFileMimeType(track.codec, delivery.url))
			.setLanguage(track.language)
			.setLabel(track.title)
			.build()
	}
