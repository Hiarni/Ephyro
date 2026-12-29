package org.jellyfin.androidtv.ui.playback

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import java.time.Instant
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.track.SUBTITLES_OFF
import org.jellyfin.playback.jellyfin.track.TrackLanguageMemory
import org.jellyfin.playback.jellyfin.track.TrackTrait
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import java.util.UUID

/** The tracks chosen for the title [item] before it starts, by their number in its file [source]. Null: nothing chosen. */
data class TrackChoice(
	val item: UUID,
	val source: String?,
	val audio: MediaStream? = null,
	/** Not null once chosen, [SUBTITLES_OFF] for none. */
	val subtitle: Int? = null,
	val subtitleStream: MediaStream? = null,
) {
	/** Asks for these tracks when it is about their title. */
	fun applyTo(options: StreamOptions, item: UUID) = if (item != this.item) options else options.copy(
		audioStreamIndex = audio?.index ?: options.audioStreamIndex,
		subtitleStreamIndex = subtitle ?: options.subtitleStreamIndex,
	)

	/** Counts for the next titles too, like a choice in the player. */
	fun rememberIn(languages: TrackLanguageMemory) {
		if (audio != null) {
			languages.audioLanguage = audio.language
			languages.audioTrait = TrackTrait(audio.displayTitle)
		}
		if (subtitle != null) {
			languages.subtitleLanguage = if (subtitleStream == null) "" else subtitleStream.language
			languages.subtitleTrait = subtitleStream?.let { TrackTrait(it.displayTitle, it.isForced) }
		}
	}
}

fun MediaSourceInfo.streamsOf(type: MediaStreamType): List<MediaStream> = mediaStreams.orEmpty().filter { it.type == type && it.index >= 0 }

/** Whether there is anything to choose before the start. */
val MediaSourceInfo.hasTrackChoice: Boolean
	get() = streamsOf(MediaStreamType.AUDIO).size > 1 || streamsOf(MediaStreamType.SUBTITLE).isNotEmpty()

/**
 * The [TrackChoice] of a page, good for one playback: what is changed in the player counts afterwards, and subtitles added there give
 * the tracks other numbers. [lastPlayback] is known a moment after the return only, so this is looked at when the choice is needed.
 */
class ChosenTracks(private val lastPlayback: () -> Instant?) {
	private var choice by mutableStateOf<TrackChoice?>(null, referentialEqualityPolicy())
	private var whenLeft: TrackChoice? = null
	private var playbackWhenLeft: Instant? = null

	val current: TrackChoice? get() = choice.takeUnless { it === whenLeft && lastPlayback() != playbackWhenLeft }

	fun choose(tracks: TrackChoice) {
		choice = tracks
	}

	/** The page is left, for the player or something else. */
	fun onLeft() {
		// One used up already must not count again
		choice = current
		whenLeft = choice
		playbackWhenLeft = lastPlayback()
	}
}
