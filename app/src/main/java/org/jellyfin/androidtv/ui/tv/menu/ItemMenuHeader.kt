package org.jellyfin.androidtv.ui.tv.menu

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction
import org.jellyfin.androidtv.util.sdk.artistNames
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

/** The title line of a card menu: the item's name and a muted line below it, if there is anything to say. */
@Immutable
data class ItemMenuHeader(
	val title: String,
	val subtitle: String?,
)

object ItemMenuHeaders {
	private const val SEPARATOR = " · "

	/** Ticks are 100 ns. */
	private const val TICKS_PER_MINUTE = 600_000_000L

	/**
	 * The header for [item], [fallbackTitle] when it has no name; [runtime] formats a runtime in whole minutes.
	 * Episodes show series and number, music its artist, programs episode title and channel, seasons their series,
	 * everything else year and runtime.
	 */
	fun of(item: BaseItemDto?, fallbackTitle: String, runtime: (minutes: Int) -> String): ItemMenuHeader {
		val title = item?.name?.takeIf { it.isNotBlank() } ?: fallbackTitle
		return ItemMenuHeader(title, item?.let { subtitle(it, runtime) })
	}

	fun subtitle(item: BaseItemDto, runtime: (minutes: Int) -> String): String? {
		val parts = when (item.type) {
			BaseItemKind.EPISODE -> listOf(item.seriesName, episodeNumber(item))
			BaseItemKind.SEASON -> listOf(item.seriesName)
			BaseItemKind.AUDIO -> listOf(item.artistNames)
			BaseItemKind.MUSIC_ALBUM -> listOf(albumArtist(item))
			BaseItemKind.MUSIC_ARTIST, BaseItemKind.PLAYLIST, BaseItemKind.TV_CHANNEL -> emptyList()
			BaseItemKind.PROGRAM -> listOf(item.episodeTitle, item.channelName)
			else -> listOf(item.productionYear?.toString(), minutes(item)?.let(runtime))
		}
		return parts.filterNot { it.isNullOrBlank() }.joinToString(SEPARATOR).ifEmpty { null }
	}

	private fun episodeNumber(item: BaseItemDto): String? {
		val season = item.parentIndexNumber ?: return null
		val episode = item.indexNumber ?: return null
		return "S$season:E$episode"
	}

	private fun albumArtist(item: BaseItemDto): String? = item.albumArtist?.takeIf { it.isNotBlank() } ?: names(item.artists)

	private fun names(list: List<String>?): String? = list?.filter { it.isNotBlank() }?.joinToString(", ")?.ifEmpty { null }

	private fun minutes(item: BaseItemDto): Int? = item.runTimeTicks?.let { (it / TICKS_PER_MINUTE).toInt() }?.takeIf { it > 0 }
}

/** A runtime in whole minutes as text, like "2 h 4 min". */
fun Context.runtimeText(minutes: Int): String =
	if (minutes >= 60) getString(R.string.hero_runtime_hours, minutes / 60, minutes % 60)
	else getString(R.string.hero_runtime_minutes, minutes)

/** The symbol left of a menu entry. */
@DrawableRes
fun ItemMenuAction.icon(): Int = when (this) {
	ItemMenuAction.PlayFirstUnwatched -> R.drawable.ic_next_up
	ItemMenuAction.Play, ItemMenuAction.PlayFromHere -> R.drawable.ic_play
	ItemMenuAction.PlayFromBeginning -> R.drawable.ic_previous
	ItemMenuAction.PlayShuffle, ItemMenuAction.PlayShuffleUnwatched, ItemMenuAction.ShuffleQueue -> R.drawable.ic_shuffle
	ItemMenuAction.AddToQueue, ItemMenuAction.AddToPlaylist -> R.drawable.ic_add
	ItemMenuAction.InstantMix -> R.drawable.ic_mix
	ItemMenuAction.MarkPlayed -> R.drawable.ic_check
	ItemMenuAction.UnmarkPlayed -> R.drawable.ic_unwatch
	ItemMenuAction.RemoveFromResume -> R.drawable.ic_delete
	ItemMenuAction.MarkFavorite, ItemMenuAction.UnmarkFavorite -> R.drawable.ic_heart
	ItemMenuAction.AddToWatchlist, ItemMenuAction.RemoveFromWatchlist -> R.drawable.ic_bookmark
	ItemMenuAction.GoToNowPlaying -> R.drawable.ic_music_album
	ItemMenuAction.RemoveFromQueue, ItemMenuAction.RemoveFromPlaylist -> R.drawable.ic_delete
	ItemMenuAction.MoveInPlaylist -> R.drawable.ic_sort
	ItemMenuAction.Open -> R.drawable.ic_guide
	ItemMenuAction.ClearQueue -> R.drawable.ic_trash
}
