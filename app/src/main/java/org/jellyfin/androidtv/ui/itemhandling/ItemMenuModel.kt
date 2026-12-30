package org.jellyfin.androidtv.ui.itemhandling

import androidx.annotation.StringRes
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.fitsPlaylist
import org.jellyfin.androidtv.data.repository.offersWatchlist
import org.jellyfin.androidtv.data.repository.onWatchlist
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.androidtv.util.sdk.compat.canResume
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.UserItemDataDto

/** What a card menu entry does. */
enum class ItemMenuAction {
	MarkFavorite,
	UnmarkFavorite,
	AddToWatchlist,
	RemoveFromWatchlist,
	AddToPlaylist,
	MarkPlayed,
	UnmarkPlayed,

	/** Forgets where a film or episode was stopped, without marking it as watched. */
	RemoveFromResume,
	Play,
	PlayShuffle,
	PlayShuffleUnwatched,

	/** Not from the saved position. */
	PlayFromBeginning,
	PlayFirstUnwatched,
	AddToQueue,
	PlayFromHere,
	RemoveFromQueue,
	GoToNowPlaying,
	InstantMix,
	ClearQueue,
	ShuffleQueue,

	/** Only in track lists, on titles with a page of their own. */
	Open,

	/** Only in playlists the user may change. */
	MoveInPlaylist,
	RemoveFromPlaylist,
}

/** Whether only a part of this series, season, collection or list was watched, so the rest can be shuffled alone. */
fun BaseItemDto.canShuffleUnwatched(userData: UserItemDataDto? = this.userData): Boolean =
	// In lists older servers leave the percentage out: then it is unknown, not nothing
	isFolder == true && !isMusic && (userData?.unplayedItemCount ?: 0) > 0 && userData?.playedPercentage != 0.0

private val BaseItemDto.isMusic
	get() = type == BaseItemKind.MUSIC_ALBUM ||
		type == BaseItemKind.MUSIC_ARTIST ||
		type == BaseItemKind.AUDIO ||
		(type == BaseItemKind.PLAYLIST && mediaType == MediaType.AUDIO)

/** One entry of a card menu, in the order the menu shows it. */
data class ItemMenuEntry(
	val action: ItemMenuAction,
	@StringRes val label: Int,
)

/** The state of the music player the menus and key rules depend on, read once when the key arrives. */
data class AudioState(
	val isPlaying: Boolean = false,
	val hasQueueItems: Boolean = false,
	val queueSize: Int = 0,
	val currentItem: BaseItemDto? = null,
	val currentEntry: QueueEntry? = null,
)

/**
 * The entries of the card menus: the item menu (MENU, Y, long press), the play menu (PLAY on containers) and the menu of
 * an entry of the music queue. Plain Kotlin, the popover only shows the entries.
 */
object ItemMenuModel {
	private val noFirstUnwatched = setOf(BaseItemKind.MUSIC_ALBUM, BaseItemKind.PLAYLIST, BaseItemKind.MUSIC_ARTIST)

	/** The menu of a card: the queue menu for entries of the music queue, the item menu for everything else. */
	fun menu(rowItem: BaseRowItem, userData: UserItemDataDto?, audio: AudioState): List<ItemMenuEntry> = when (rowItem) {
		is AudioQueueBaseRowItem -> queueMenu(rowItem.baseItem, userData, audio)
		else -> rowItem.baseItem?.let { itemMenu(it, userData) }.orEmpty()
	}

	fun itemMenu(item: BaseItemDto, userData: UserItemDataDto?): List<ItemMenuEntry> = buildList {
		val isFolder = item.isFolder == true
		if (item.canPlay()) {
			val unplayed = userData?.unplayedItemCount ?: 0
			if (isFolder && item.type !in noFirstUnwatched && unplayed > 0) {
				addEntry(ItemMenuAction.PlayFirstUnwatched, R.string.lbl_play_first_unwatched)
			}
			addEntry(ItemMenuAction.Play, if (isFolder) R.string.lbl_play_all else R.string.lbl_play)
			if (!isFolder && item.canResume) addEntry(ItemMenuAction.PlayFromBeginning, R.string.lbl_from_beginning)
			if (isFolder) addEntry(ItemMenuAction.PlayShuffle, R.string.lbl_shuffle_all)
			if (item.canShuffleUnwatched(userData)) addEntry(ItemMenuAction.PlayShuffleUnwatched, R.string.shuffle_unwatched)
		}

		if (item.isMusic) {
			addEntry(ItemMenuAction.AddToQueue, R.string.lbl_add_to_queue)
			if (item.type != BaseItemKind.PLAYLIST) addEntry(ItemMenuAction.InstantMix, R.string.lbl_instant_mix)
		} else if (userData?.played == true) {
			addEntry(ItemMenuAction.UnmarkPlayed, R.string.lbl_mark_unplayed)
		} else {
			addEntry(ItemMenuAction.MarkPlayed, R.string.lbl_mark_played)
		}
		if (!isFolder && !item.isMusic && (userData?.playbackPositionTicks ?: 0) > 0) {
			addEntry(ItemMenuAction.RemoveFromResume, R.string.resume_remove)
		}

		addFavorite(userData)
		if (item.offersWatchlist(userData)) {
			if (userData.onWatchlist) addEntry(ItemMenuAction.RemoveFromWatchlist, R.string.watchlist_remove)
			else addEntry(ItemMenuAction.AddToWatchlist, R.string.watchlist_add)
		}
		if (item.fitsPlaylist()) addEntry(ItemMenuAction.AddToPlaylist, R.string.playlist_add)
	}

	fun playMenu(item: BaseItemDto, isMusic: Boolean): List<ItemMenuEntry> = buildList {
		if (!isMusic && item.type != BaseItemKind.PLAYLIST) addEntry(ItemMenuAction.PlayFirstUnwatched, R.string.lbl_play_first_unwatched)
		addEntry(ItemMenuAction.Play, R.string.lbl_play_all)
		addEntry(ItemMenuAction.PlayShuffle, R.string.lbl_shuffle_all)
		if (!isMusic && item.canShuffleUnwatched()) addEntry(ItemMenuAction.PlayShuffleUnwatched, R.string.shuffle_unwatched)
		if (isMusic) addEntry(ItemMenuAction.AddToQueue, R.string.lbl_add_to_queue)
	}

	fun queueMenu(item: BaseItemDto?, userData: UserItemDataDto?, audio: AudioState): List<ItemMenuEntry> = buildList {
		// The old Java code compared instances: only the playing entry's own item hides "play from here"
		if (item !== audio.currentItem) addEntry(ItemMenuAction.PlayFromHere, R.string.lbl_play_from_here)
		addEntry(ItemMenuAction.GoToNowPlaying, R.string.lbl_goto_now_playing)
		if (audio.queueSize > 1) addEntry(ItemMenuAction.ShuffleQueue, R.string.lbl_shuffle_queue)
		addFavorite(userData)
		addEntry(ItemMenuAction.RemoveFromQueue, R.string.lbl_remove_from_queue)
		if (audio.hasQueueItems) addEntry(ItemMenuAction.ClearQueue, R.string.lbl_clear_queue)
	}

	private fun MutableList<ItemMenuEntry>.addFavorite(userData: UserItemDataDto?) {
		if (userData == null) return
		if (userData.isFavorite) addEntry(ItemMenuAction.UnmarkFavorite, R.string.lbl_remove_favorite)
		else addEntry(ItemMenuAction.MarkFavorite, R.string.lbl_add_favorite)
	}

	private fun MutableList<ItemMenuEntry>.addEntry(action: ItemMenuAction, @StringRes label: Int) {
		add(ItemMenuEntry(action, label))
	}
}
