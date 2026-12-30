package org.jellyfin.androidtv.ui.tv.tracks

import androidx.compose.runtime.Immutable
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.fitsPlaylist
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuEntry
import org.jellyfin.androidtv.ui.tv.details.DetailAction
import org.jellyfin.androidtv.ui.tv.details.DetailButton
import org.jellyfin.androidtv.ui.tv.details.ResumeLabel
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import java.util.UUID

/** One line of a track list. A playlist can hold the same title twice, so [key] also counts how often it came before. */
@Immutable
data class Track(val key: String, val item: BaseItemDto)

/**
 * The line of [tracks] with the song [id] that plays, null when it is not in the list. In the list twice it is the one at
 * [index], where it is in the queue plus the lines before that were left out. Shuffled nobody can tell, then it is the first.
 */
fun playingTrack(tracks: List<Track>, id: UUID?, index: Int): Track? =
	if (id == null) null else tracks.getOrNull(index)?.takeIf { it.item.id == id } ?: tracks.firstOrNull { it.item.id == id }

/** The lines for [items], with keys that stay the same when the list is loaded again. */
fun tracksOf(items: List<BaseItemDto>): List<Track> {
	val seen = HashMap<UUID, Int>()
	return items.map { item ->
		val before = seen[item.id] ?: 0
		seen[item.id] = before + 1
		Track("${item.id}:$before", item)
	}
}

/** An album, a playlist or the favorite songs, with what is on it. */
data class TrackListState(
	/** Made up for the favorite songs, the server has no title for them. */
	val item: BaseItemDto,
	val isFavorites: Boolean = false,
	val tracks: List<Track> = emptyList(),
	/** The server answered, or won't. */
	val loaded: Boolean = false,
	/** Whose backdrop is shown: that of the list, else that of one of its titles. */
	val backdrop: BaseItemDto? = null,
	/** The user may change this playlist. */
	val editable: Boolean = false,
	/** The line that is being moved, by its key. */
	val moving: String? = null,
) {
	/** Whether [track] can be moved: the server cannot tell a title from its second one in the list. */
	fun canMove(track: Track): Boolean {
		val entry = track.item.playlistItemId ?: return false
		return editable && tracks.size > 1 && tracks.count { it.item.playlistItemId == entry } == 1
	}
}

/** [tracks] with the line [key] moved [by] places, as far as the list goes. */
fun movedTrack(tracks: List<Track>, key: String, by: Int): List<Track> {
	val from = tracks.indexOfFirst { it.key == key }
	if (from < 0) return tracks
	val to = (from + by).coerceIn(tracks.indices)
	return if (to == from) tracks else tracks.toMutableList().apply { add(to, removeAt(from)) }
}

/** These lines in the order of [keys]. */
fun List<Track>.inOrder(keys: List<String>): List<Track> {
	val places = keys.withIndex().associate { (index, key) -> key to index }
	return sortedBy { places[it.key] ?: keys.size }
}

/** What a line says. */
@Immutable
data class TrackText(val title: String, val subtitle: String?, val watched: Boolean) {
	companion object {
		/** A song with its artist, an episode with its series, everything else by its name; [fullName] names the episode. */
		fun of(item: BaseItemDto, fullName: (BaseItemDto) -> String?): TrackText {
			val name = item.name.orEmpty()
			if (item.type == BaseItemKind.AUDIO) {
				val artist = item.artists?.firstOrNull()?.ifBlank { null } ?: item.albumArtist?.ifBlank { null }
				return TrackText(name, artist, watched = false)
			}
			val watched = item.mediaType == MediaType.VIDEO && item.userData?.played == true
			val series = item.seriesName?.let { fullName(item) }?.ifBlank { null }
			return if (series != null) TrackText(series, name, watched) else TrackText(name, null, watched)
		}
	}
}

object TrackListActions {
	/** The buttons of the header. With a music queue an album goes to its end first, playing it would replace the queue. */
	fun buttons(state: TrackListState, hasQueue: Boolean): List<DetailButton> = buildList {
		val item = state.item
		val isAlbum = item.type == BaseItemKind.MUSIC_ALBUM
		val isList = state.isFavorites || item.isFolder == true
		if (state.isFavorites || item.canPlay()) {
			resumeIndex(state)?.let { index ->
				val total = maxOf(state.tracks.size, item.childCount ?: 0)
				add(DetailButton(DetailAction.RESUME, resume = ResumeLabel.Title(index + 1, total)))
			}
			if (isAlbum && hasQueue) add(DetailButton(DetailAction.QUEUE))
			add(DetailButton(DetailAction.PLAY, text = if (isList) R.string.lbl_play_all else R.string.lbl_play))
			if (isList) add(DetailButton(DetailAction.SHUFFLE))
		}
		if (state.isFavorites) return@buildList
		if (isAlbum) add(DetailButton(DetailAction.INSTANT_MIX))
		add(DetailButton(DetailAction.FAVORITE, active = item.userData?.isFavorite == true))
		if (!item.albumArtists.isNullOrEmpty()) add(DetailButton(DetailAction.OPEN_ARTIST))
	}

	private val Track.isVideo get() = item.mediaType == MediaType.VIDEO
	private val Track.isWatched get() = isVideo && item.userData?.played == true

	/**
	 * The line a playlist goes on with: its first film or episode that was not watched. Null while none was started and
	 * when all were seen, then it only plays from the beginning.
	 */
	fun resumeIndex(state: TrackListState): Int? {
		if (state.item.type != BaseItemKind.PLAYLIST) return null
		val index = state.tracks.indexOfFirst { it.isVideo && !it.isWatched }
		if (index < 0) return null
		val started = (state.tracks[index].item.userData?.playbackPositionTicks ?: 0) > 0
		return index.takeIf { started || state.tracks.any { it.isWatched } }
	}

	/** How many films and episodes of a playlist were watched, null without any. */
	fun watchedCount(state: TrackListState): Int? =
		if (state.item.type != BaseItemKind.PLAYLIST) null else state.tracks.count { it.isWatched }.takeIf { it > 0 }

	/** Whether only some of the films and episodes of a playlist were watched. */
	fun canShuffleUnwatched(state: TrackListState): Boolean =
		state.item.type == BaseItemKind.PLAYLIST && state.tracks.any { it.isWatched } && state.tracks.any { it.isVideo && !it.isWatched }

	/** The menu of a line of [state]. */
	fun menu(state: TrackListState, track: Track): List<ItemMenuEntry> = buildList {
		addAll(menu(track.item))
		if (state.canMove(track)) add(ItemMenuEntry(ItemMenuAction.MoveInPlaylist, R.string.playlist_move))
		if (state.editable && track.item.playlistItemId != null) add(ItemMenuEntry(ItemMenuAction.RemoveFromPlaylist, R.string.playlist_remove))
	}

	fun menu(item: BaseItemDto): List<ItemMenuEntry> = buildList {
		val isSong = item.type == BaseItemKind.AUDIO
		if (!isSong) add(ItemMenuEntry(ItemMenuAction.Open, R.string.lbl_open))
		add(ItemMenuEntry(ItemMenuAction.PlayFromHere, R.string.lbl_play_from_here))
		add(ItemMenuEntry(ItemMenuAction.Play, R.string.lbl_play))
		if (isSong) {
			add(ItemMenuEntry(ItemMenuAction.AddToQueue, R.string.lbl_add_to_queue))
			add(ItemMenuEntry(ItemMenuAction.InstantMix, R.string.lbl_instant_mix))
		}
		val userData = item.userData
		if (!isSong && userData != null) add(
			if (userData.played) ItemMenuEntry(ItemMenuAction.UnmarkPlayed, R.string.lbl_mark_unplayed)
			else ItemMenuEntry(ItemMenuAction.MarkPlayed, R.string.lbl_mark_played)
		)
		if (userData != null) add(
			if (userData.isFavorite) ItemMenuEntry(ItemMenuAction.UnmarkFavorite, R.string.lbl_remove_favorite)
			else ItemMenuEntry(ItemMenuAction.MarkFavorite, R.string.lbl_add_favorite)
		)
		if (item.fitsPlaylist()) add(ItemMenuEntry(ItemMenuAction.AddToPlaylist, R.string.playlist_add))
	}
}

/** Where the lines of the list may stand, as parts of the height of the screen. */
private const val HIGHEST = 0.25f
private const val LOWEST = 0.6f

/**
 * How far to scroll for a line at [offset] in a list of [height]: only once it would leave the middle of the screen, so
 * there is always something to see in both directions.
 */
fun trackScrollDistance(offset: Float, height: Float): Float = when {
	offset < height * HIGHEST -> offset - height * HIGHEST
	offset > height * LOWEST -> offset - height * LOWEST
	else -> 0f
}
