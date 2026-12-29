package org.jellyfin.playback.jellyfin.track

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.plus
import org.jellyfin.playback.core.backend.TrackSelectionResult
import org.jellyfin.playback.core.element.ElementKey
import org.jellyfin.playback.core.element.element
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamAudioTrack
import org.jellyfin.playback.core.mediastream.MediaStreamService
import org.jellyfin.playback.core.mediastream.MediaStreamSubtitleTrack
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.plugin.PlayerService
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.jellyfin.mediastream.StreamRestartService
import org.jellyfin.playback.jellyfin.mediastream.isLiveTvChannel
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.TranscodePolicy
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.isVideoPlayback
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.sdk.model.extensions.ticks
import timber.log.Timber
import kotlin.time.Duration

/** The audio and subtitle tracks of the playing video and which of them play. */
data class PlaybackTracks(
	/** The entry the tracks belong to, null when no video plays. */
	val entry: QueueEntry? = null,
	val audio: List<MediaStreamAudioTrack> = emptyList(),
	val subtitles: List<MediaStreamSubtitleTrack> = emptyList(),
	/** Index of the playing audio track, null when it is not known. */
	val selectedAudio: Int? = null,
	/** Index of the shown subtitle track, or [SUBTITLES_OFF]. */
	val selectedSubtitle: Int = SUBTITLES_OFF,
)

/** A subtitle track a file did not have when its stream was made. */
data class AddedSubtitle(val index: Int, val language: String?, val title: String?, val forced: Boolean)

/**
 * What [TrackSelectionService.showAdded] asked for. The [subtitle] to show, null for the one in the language chosen last. [audio] and
 * [subtitles] have the new numbers by those of the stream there was before, [old]. The options of the entry have the new ones.
 */
private class Arriving(
	val old: PlayableMediaStream,
	val subtitle: Int?,
	val audio: Map<Int, Int?>,
	val subtitles: Map<Int, Int?>,
) {
	fun subtitleNumber(index: Int): Int? = if (index == SUBTITLES_OFF) SUBTITLES_OFF else subtitles[index]
	fun showing(index: Int) = Arriving(old, subtitleNumber(index), audio, subtitles)

	/** [options] with the numbers of [old]. */
	fun inOldNumbers(options: StreamOptions) = options.copy(
		audioStreamIndex = options.audioStreamIndex?.let { number -> audio.keys.firstOrNull { audio[it] == number } },
		subtitleStreamIndex = options.subtitleStreamIndex?.let { number ->
			if (number == SUBTITLES_OFF) number else subtitles.keys.firstOrNull { subtitles[it] == number }
		},
	)
}

private val arrivingKey = ElementKey<Arriving>("Arriving")

/** Until that stream is there. Stays when it does not come, also while others play: the file on the server has changed. */
private var QueueEntry.arriving by element(arrivingKey)

/**
 * Chooses the tracks of each video when it starts and switches them for the user, like the legacy player: in the player when the
 * stream has them, otherwise with a new stream at the current position (see [audioAction] and [subtitleAction]). A choice is kept for
 * the item in its [StreamOptions] and by language and title for the next ones in [languages].
 *
 * Main thread only. The music path has no track choice (see [isVideoPlayback]).
 */
class TrackSelectionService(
	private val streamRestartService: StreamRestartService,
	private val languages: TrackLanguageMemory,
	// Immediate: the choice has to be made in the main thread step that starts a stream, before the player chooses by itself
	private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) : PlayerService() {
	private val _tracks = MutableStateFlow(PlaybackTracks())
	val tracks: StateFlow<PlaybackTracks> = _tracks.asStateFlow()

	private var currentStream: PlayableMediaStream? = null
	private var lastEntry: QueueEntry? = null

	/** The tracks of the current entry the player last took, to go back to when the server has no stream with others. */
	private var takenAudio: Taken? = null
	private var takenSubtitle: Taken? = null

	/** The audio tracks of the current entry the player can't play from the file. */
	private var refusedAudio: Set<Int> = emptySet()

	/** [index] is null before the player took any. [language] and [trait] are what [languages] had then. */
	private class Taken(val index: Int?, val language: String?, val trait: TrackTrait?)

	override suspend fun onInitialize() {
		manager.getService<MediaStreamService>()?.currentStream
			?.onEach { stream -> onStreamChanged(stream) }
			?.launchIn(coroutineScope + mainDispatcher)
	}

	private fun onStreamChanged(stream: PlayableMediaStream?) {
		currentStream = stream
		updateTaken(stream?.queueEntry)
		if (stream?.queueEntry?.arriving?.old !== stream) stream?.queueEntry?.arriving = null
		if (stream != null) forgetStartOfLastEntry(stream.queueEntry)
		val options = stream?.queueEntry?.streamOptions
		if (stream == null || options == null || !stream.queueEntry.isVideoPlayback) {
			_tracks.value = PlaybackTracks()
			return
		}

		// A live channel the server did not look into has tracks without a number (-1). Nobody can ask for those, the player finds
		// them by itself
		val audio = stream.tracks.filterIsInstance<MediaStreamAudioTrack>().filter { it.index >= 0 }
		val subtitles = stream.tracks.filterIsInstance<MediaStreamSubtitleTrack>().filter { it.index >= 0 }
		// The user can come back to a stream from before the file changed
		val requested = stream.queueEntry.arriving?.inOldNumbers(options) ?: options
		_tracks.value = PlaybackTracks(
			entry = stream.queueEntry,
			audio = audio,
			subtitles = subtitles,
			selectedAudio = chooseAudioTrack(audio, requested.audioStreamIndex, languages.audioLanguage, stream.audioIndex, languages.audioTrait),
			selectedSubtitle = chooseSubtitleTrack(
				subtitles, requested.subtitleStreamIndex, languages.subtitleLanguage, stream.subtitleIndex, languages.subtitleTrait,
			),
		)
		// The stream starts only now: a resume position may not have reached the player yet
		val startPosition = state.positionInfo.active.takeIf { it > Duration.ZERO } ?: options.startTicks?.ticks
		applySelection(stream, options, startPosition, starts = true)
	}

	/** What was taken counts for the other streams of [entry] too, under the new numbers when its file changed. */
	private fun updateTaken(entry: QueueEntry?) {
		val coming = entry?.arriving
		if (entry == null || entry !== lastEntry || takenAudio == null) {
			takenAudio = Taken(null, languages.audioLanguage, languages.audioTrait).takeIf { entry != null }
			takenSubtitle = Taken(null, languages.subtitleLanguage, languages.subtitleTrait).takeIf { entry != null }
			refusedAudio = emptySet()
		} else if (coming != null) {
			takenAudio = takenAudio?.run { Taken(index?.let(coming.audio::get), language, trait) }
			takenSubtitle = takenSubtitle?.run { Taken(index?.let(coming::subtitleNumber), language, trait) }
			refusedAudio = refusedAudio.mapNotNull(coming.audio::get).toSet()
		}
	}

	/** The start position counts once: going back to an entry plays it from its beginning, also when it needs a new stream. */
	private fun forgetStartOfLastEntry(entry: QueueEntry) {
		val last = lastEntry
		if (last === entry) return
		last?.streamOptions?.let { options -> last.streamOptions = options.copy(startTicks = null) }
		lastEntry = entry
	}

	/**
	 * Play the audio track with this [index]. Returns false when there is no such track, no video plays, or it can't be played with the
	 * current settings.
	 */
	fun selectAudio(index: Int): Boolean {
		val stream = selectableStream() ?: return false
		val options = stream.queueEntry.streamOptions ?: return false
		val track = _tracks.value.audio.firstOrNull { it.index == index } ?: return false
		if (audioAction(track, stream, options.canTranscode) == TrackAction.UNAVAILABLE) return false

		// Counts for the next items too, also when this one plays it already
		languages.audioLanguage = track.language
		languages.audioTrait = TrackTrait(track.title)
		stream.queueEntry.streamOptions = options.copy(audioStreamIndex = audioNumber(stream.queueEntry, index))
		if (_tracks.value.selectedAudio == index) {
			if (takenAudio?.index == index) takenAudio = Taken(index, languages.audioLanguage, languages.audioTrait)
			return true
		}

		Timber.i("Switching audio from ${_tracks.value.selectedAudio} to $index")
		_tracks.value = _tracks.value.copy(selectedAudio = index)
		applySelection(stream, stream.queueEntry.streamOptions ?: return false)
		return true
	}

	/**
	 * Show the subtitle track with this [index], or none with [SUBTITLES_OFF] or an index that does not exist. Returns false when no
	 * video plays or the subtitles can't be shown (they are off then).
	 */
	fun selectSubtitle(index: Int): Boolean {
		val stream = selectableStream() ?: return false
		val options = stream.queueEntry.streamOptions ?: return false
		if (_tracks.value.selectedSubtitle == index) return true

		val track = _tracks.value.subtitles.firstOrNull { it.index == index }
		languages.subtitleLanguage = if (track == null) "" else track.language
		languages.subtitleTrait = track?.let { TrackTrait(it.title, it.isForced) }

		Timber.i("Switching subtitles from ${_tracks.value.selectedSubtitle} to ${track?.index}")
		val chosen = track?.index ?: SUBTITLES_OFF
		// Instead of the ones just added
		stream.queueEntry.arriving = stream.queueEntry.arriving?.showing(chosen)
		stream.queueEntry.streamOptions = options.copy(subtitleStreamIndex = subtitleNumber(stream.queueEntry, chosen))
		_tracks.value = _tracks.value.copy(selectedSubtitle = chosen)
		applySelection(stream, stream.queueEntry.streamOptions ?: return false)
		return _tracks.value.selectedSubtitle == index
	}

	/**
	 * The file got the subtitles [added], which can move the numbers of its other tracks: ask for the stream again and show them.
	 * [audio] are the numbers of the audio tracks now, in the order of [tracks]; [subtitles] the new number of each one there was
	 * right before, by the old one. Returns false when [entry] is not playing anymore.
	 */
	fun showAdded(entry: QueueEntry, added: AddedSubtitle, audio: List<Int>, subtitles: Map<Int, Int>): Boolean {
		val stream = selectableStream()?.takeIf { it.queueEntry === entry } ?: return false
		languages.subtitleLanguage = added.language
		languages.subtitleTrait = TrackTrait(added.title, added.forced)
		val numbers = _tracks.value.audio.mapIndexed { place, track -> track.index to audio.getOrNull(place) }.toMap()
		// The stream can be from before other added ones
		val subtitleNumbers = _tracks.value.subtitles.associate { it.index to subtitleNumber(entry, it.index)?.let(subtitles::get) }
		// Before the restart, its stream can be there at once
		entry.arriving = Arriving(stream, added.index, numbers, subtitleNumbers)
		return streamRestartService.restart(entry) { options ->
			options.copy(
				audioStreamIndex = _tracks.value.selectedAudio?.takeIf { options.audioStreamIndex != null }?.let(numbers::get),
				subtitleStreamIndex = added.index,
			)
		}
	}

	/** The number of the audio track [index] in the next stream of [entry]. */
	private fun audioNumber(entry: QueueEntry, index: Int): Int? {
		val coming = entry.arriving ?: return index
		return coming.audio[index]
	}

	/** The same for the subtitles [index]. Null when they are gone, those in the language chosen last show then. */
	private fun subtitleNumber(entry: QueueEntry, index: Int): Int? {
		val coming = entry.arriving ?: return index
		return coming.subtitleNumber(index)
	}

	/** The playing stream when it is still the one of the current entry, not one that is about to be left. */
	private fun selectableStream(): PlayableMediaStream? = currentStream?.takeIf { stream ->
		_tracks.value.entry === stream.queueEntry && manager.queue.entry.value === stream.queueEntry
	}

	/**
	 * Bring [stream] in line with the selection in [tracks]: in the player, or with one new stream for everything it can't do.
	 * [starts] when the stream is the answer to [options], not when the user just changed them.
	 */
	private fun applySelection(
		stream: PlayableMediaStream,
		options: StreamOptions,
		startPosition: Duration? = null,
		starts: Boolean = false,
	) {
		val selection = _tracks.value
		val audio = selection.audio.firstOrNull { it.index == selection.selectedAudio }
		val subtitle = selection.subtitles.firstOrNull { it.index == selection.selectedSubtitle }

		val audioAction = audio?.let { audioAction(it, stream, options.canTranscode) } ?: TrackAction.IN_PLACE
		var subtitleAction = subtitleAction(subtitle, stream, options.burnInSubtitles, options.canTranscode)
		// Off takes a new stream as well when the server drew them into the picture
		if (subtitleAction == TrackAction.RE_RESOLVE && !options.canTranscode) subtitleAction = TrackAction.UNAVAILABLE
		if (subtitleAction == TrackAction.UNAVAILABLE) {
			Timber.w("Subtitles ${subtitle?.index} can't be shown, turning them off")
			turnOffSubtitles()
		}

		// The server was asked for this track and sent the original file without it: only a converted one is left to ask for, once
		val refused = starts && audio != null && options.audioStreamIndex == audioNumber(stream.queueEntry, audio.index)
		val restartAudio = audioAction == TrackAction.RE_RESOLVE && !(refused && !options.enableDirectPlay)
		val restartSubtitle = subtitleAction == TrackAction.RE_RESOLVE || subtitleAction == TrackAction.BURN_IN
		if (restartAudio || restartSubtitle) {
			restart(stream, startPosition) {
				it.copy(
					audioStreamIndex = audio?.let { track -> audioNumber(stream.queueEntry, track.index) } ?: it.audioStreamIndex,
					enableDirectPlay = it.enableDirectPlay && !(restartAudio && refused),
				)
			}
			return
		}

		// Nothing to choose from with one audio track, and a converted stream has only one. Subtitles in the picture need nothing from
		// the player, others must not cover them
		val oneAudioTrack = stream.conversionMethod != MediaConversionMethod.None || selection.audio.size == 1
		// The player may answer at once, and that may ask for a new stream too
		val restarting = !starts && streamRestartService.isRestarting(stream.queueEntry)
		val audioInPlace = audio?.takeIf { audioAction == TrackAction.IN_PLACE }
		val shown = subtitle.takeUnless { subtitleAction == TrackAction.UNAVAILABLE }
		selectInPlayer(
			stream = stream,
			audio = audioInPlace.takeUnless { oneAudioTrack },
			subtitle = shown.takeUnless { it?.index == stream.burnedInSubtitleIndex },
			takes = audioInPlace?.index to (shown?.index ?: SUBTITLES_OFF),
		) { result -> onSelectionResult(stream, audio, subtitle, result) }

		// A new stream was on its way for another reason, it was asked for without this choice. The options have it already
		if (restarting) streamRestartService.restart(stream.queueEntry) { it }
	}

	/**
	 * Tell the player to play [audio], null for its own choice, and to show [subtitle]. [takes] are the audio track (null when it is
	 * not known) and the subtitles that play once it did.
	 */
	private fun selectInPlayer(
		stream: PlayableMediaStream,
		audio: MediaStreamAudioTrack?,
		subtitle: MediaStreamSubtitleTrack?,
		takes: Pair<Int?, Int>,
		onResult: (TrackSelectionResult) -> Unit,
	) {
		// As they are now: the player may answer after the next choice
		val (audioIndex, subtitleIndex) = takes
		val asAudio = Taken(audioIndex, languages.audioLanguage, languages.audioTrait)
		val asSubtitle = Taken(subtitleIndex, languages.subtitleLanguage, languages.subtitleTrait)
		manager.backend.selectTracks(audio, subtitle) { result ->
			if (selectableStream() === stream) {
				if (!result.audioSelected) {
					refusedAudio += setOfNotNull(audioIndex)
				} else if (audioIndex != null) {
					takenAudio = asAudio
					refusedAudio -= audioIndex
				}
				takenSubtitle = asSubtitle.takeIf { result.subtitleSelected } ?: Taken(SUBTITLES_OFF, asSubtitle.language, asSubtitle.trait)
			}
			onResult(result)
		}
	}

	/** The player does not have a track that should be in the stream, or can't decode it: ask the server once, then give up. */
	private fun onSelectionResult(
		stream: PlayableMediaStream,
		audio: MediaStreamAudioTrack?,
		subtitle: MediaStreamSubtitleTrack?,
		result: TrackSelectionResult,
	) {
		if (selectableStream() !== stream || (result.audioSelected && result.subtitleSelected)) return
		val options = stream.queueEntry.streamOptions ?: return

		val changeAudio = audioFallback(stream, options, audio).takeUnless { result.audioSelected }
		val restartSubtitle = !result.subtitleSelected && options.canTranscode &&
			stream.conversionMethod != MediaConversionMethod.None && subtitle?.index != stream.subtitleIndex
		if (!result.subtitleSelected && !restartSubtitle) {
			Timber.w("The player has no subtitles ${subtitle?.index}, turning them off")
			turnOffSubtitles()
		}

		if (changeAudio != null || restartSubtitle) restart(stream) { changeAudio?.invoke(it) ?: it }
	}

	/**
	 * How to get [audio] from the server after the player failed to play it, null to leave the player's choice. That is the server's
	 * default when nobody chose another one: no reason to convert the video.
	 */
	private fun audioFallback(
		stream: PlayableMediaStream,
		options: StreamOptions,
		audio: MediaStreamAudioTrack?,
	): ((StreamOptions) -> StreamOptions)? = when {
		audio == null || !options.canTranscode -> null
		options.audioStreamIndex == null && languages.audioLanguage == null && languages.audioTrait == null -> null
		audio.index != stream.audioIndex -> { it -> it.copy(audioStreamIndex = audioNumber(stream.queueEntry, audio.index)) }
		// Asked for this track, the server still sent the original file: take a stream with only this track
		stream.conversionMethod == MediaConversionMethod.None && options.enableDirectPlay -> { it ->
			it.copy(audioStreamIndex = audioNumber(stream.queueEntry, audio.index), enableDirectPlay = false)
		}

		else -> null
	}

	private fun turnOffSubtitles() {
		_tracks.value = _tracks.value.copy(selectedSubtitle = SUBTITLES_OFF)
	}

	private fun restart(stream: PlayableMediaStream, position: Duration? = null, change: (StreamOptions) -> StreamOptions) {
		val coming = stream.queueEntry.arriving
		val subtitle = if (coming != null) coming.subtitle else _tracks.value.selectedSubtitle
		// The server may have nothing but the file, when the user may not have it converted: better that with other tracks than none
		val file = stream.conversionMethod == MediaConversionMethod.None && stream.liveStreamId == null
		streamRestartService.restart(stream.queueEntry, position, keepOld = file, onKept = { goBackToPlaying(stream) }) { options ->
			change(options).copy(subtitleStreamIndex = subtitle)
		}
	}

	/** There is no stream with the chosen tracks, the file [stream] plays on: with those of them it has, else with what it had before. */
	private fun goBackToPlaying(stream: PlayableMediaStream) {
		if (selectableStream() !== stream) return
		val entry = stream.queueEntry
		val options = entry.streamOptions ?: return
		val current = _tracks.value
		val playable = current.audio.filter {
			it.index !in refusedAudio && audioAction(it, stream, options.canTranscode) == TrackAction.IN_PLACE
		}
		val showable = current.subtitles.filter {
			subtitleAction(it, stream, options.burnInSubtitles, options.canTranscode) == TrackAction.IN_PLACE
		}
		val audio = listOf(current.selectedAudio, takenAudio?.index, stream.audioIndex)
			.firstNotNullOfOrNull { index -> playable.firstOrNull { it.index == index } } ?: playable.firstOrNull()
		if (audio?.index != current.selectedAudio) {
			languages.audioLanguage = takenAudio?.language
			languages.audioTrait = takenAudio?.trait
		}

		// The added subtitles may only have failed together with the audio
		val coming = entry.arriving
		val waiting = coming != null && coming.subtitle != coming.subtitleNumber(current.selectedSubtitle)
		if (coming != null && waiting && audio != null && audio.index != current.selectedAudio) {
			_tracks.value = current.copy(selectedAudio = audio.index)
			restart(stream) { it.copy(audioStreamIndex = coming.audio[audio.index]) }
			return
		}

		val subtitle = listOf(current.selectedSubtitle, takenSubtitle?.index)
			.firstNotNullOfOrNull { index -> if (index == SUBTITLES_OFF) index else showable.firstOrNull { it.index == index }?.index }
			?: SUBTITLES_OFF
		if (subtitle != current.selectedSubtitle || (coming != null && coming.subtitle != coming.subtitleNumber(subtitle))) {
			languages.subtitleLanguage = takenSubtitle?.language
			languages.subtitleTrait = takenSubtitle?.trait
		}

		Timber.w("No stream with the chosen tracks, going on with ${audio?.index} and $subtitle")
		// The file stays the changed one: the next request still needs the new numbers
		entry.arriving = coming?.showing(subtitle)
		_tracks.value = current.copy(selectedAudio = audio?.index, selectedSubtitle = subtitle)
		entry.streamOptions = options.copy(
			audioStreamIndex = audio?.let { audioNumber(entry, it.index) },
			subtitleStreamIndex = subtitleNumber(entry, subtitle),
		)
		selectInPlayer(
			stream = stream,
			audio = audio.takeIf { current.audio.size > 1 },
			subtitle = showable.firstOrNull { it.index == subtitle },
			takes = audio?.index to subtitle,
		) { result ->
			if (selectableStream() === stream) {
				// The player may not have seen this audio before. It does not get it again, so this ends
				if (!result.audioSelected) goBackToPlaying(stream) else if (!result.subtitleSelected) turnOffSubtitles()
			}
		}
	}

	// Live TV ignores the transcode setting
	private val StreamOptions.canTranscode: Boolean
		get() = transcodePolicy != TranscodePolicy.NEVER || currentStream?.queueEntry?.baseItem?.isLiveTvChannel == true
}
