package org.jellyfin.androidtv.ui.tv.details

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.TrackChoice
import org.jellyfin.androidtv.ui.playback.streamsOf
import org.jellyfin.androidtv.ui.tv.library.LibraryChoice
import org.jellyfin.androidtv.ui.tv.library.LibraryChoiceMenu
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import org.jellyfin.playback.jellyfin.track.SUBTITLES_OFF
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import java.util.UUID

/** A line of the menu and the choice it makes. */
internal class TrackEntry(val choice: LibraryChoice, val result: TrackChoice)

internal class TrackTexts(val audio: String, val subtitles: String, val off: String)

private fun MediaStream.label() = displayTitle ?: language ?: codec?.uppercase().orEmpty()

/** The tracks of the file [source] of [item]; checked is what [chosen] says, or else what the server would play. */
internal fun trackEntries(item: UUID, source: MediaSourceInfo, chosen: TrackChoice?, texts: TrackTexts): List<TrackEntry> = buildList {
	val now = chosen?.takeIf { it.item == item && it.source == source.id } ?: TrackChoice(item, source.id)
	val audio = source.streamsOf(MediaStreamType.AUDIO)
	val playing = now.audio?.index ?: source.defaultAudioStreamIndex?.takeIf { index -> audio.any { it.index == index } } ?: audio.firstOrNull()?.index
	if (audio.size > 1) audio.forEachIndexed { index, stream ->
		add(TrackEntry(LibraryChoice(stream.label(), stream.index == playing, title = texts.audio.takeIf { index == 0 }), now.copy(audio = stream)))
	}

	val subtitles = source.streamsOf(MediaStreamType.SUBTITLE)
	if (subtitles.isEmpty()) return@buildList
	val shown = (now.subtitle ?: source.defaultSubtitleStreamIndex)?.takeIf { index -> subtitles.any { it.index == index } }
	add(TrackEntry(LibraryChoice(texts.off, shown == null, title = texts.subtitles), now.copy(subtitle = SUBTITLES_OFF, subtitleStream = null)))
	for (stream in subtitles) {
		add(TrackEntry(LibraryChoice(stream.label(), stream.index == shown), now.copy(subtitle = stream.index, subtitleStream = stream)))
	}
}

/** Audio and subtitles for the start. It stays open for the second choice, back closes it. */
@Composable
fun TrackMenu(
	item: UUID,
	source: MediaSourceInfo,
	chosen: TrackChoice?,
	anchor: TvMenuAnchorSource,
	onChoose: (TrackChoice) -> Unit,
	onClose: () -> Unit,
) {
	val texts = TrackTexts(stringResource(R.string.player_audio), stringResource(R.string.player_subtitles), stringResource(R.string.player_off))
	val entries = trackEntries(item, source, chosen, texts)
	LibraryChoiceMenu(
		entries = entries.map { it.choice },
		anchor = anchor,
		onPick = { index -> entries.getOrNull(index)?.let { onChoose(it.result) } },
		onClose = onClose,
		staysOpen = true,
	)
}
