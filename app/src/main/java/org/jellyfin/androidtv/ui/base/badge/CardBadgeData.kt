package org.jellyfin.androidtv.ui.base.badge

import androidx.compose.runtime.Immutable
import org.jellyfin.androidtv.preference.constant.WatchedIndicatorBehavior
import org.jellyfin.androidtv.ui.tv.card.CardRecording
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType

private val progressMediaTypes = setOf(MediaType.VIDEO, MediaType.BOOK)

/**
 * What one card has to show besides its cover: the watched mark or the number of unwatched episodes (already filtered
 * by the watched indicator setting), the favourite heart, the saved progress (null: none) and a recording. Whether and
 * how each shows is up to the shared [CardBadgeLook].
 */
@Immutable
data class CardBadgeData(
	val watched: Boolean = false,
	val unplayedCount: Int = 0,
	val favorite: Boolean = false,
	val progress: Float? = null,
	val recording: CardRecording = CardRecording.NONE,
)

/**
 * The badges of this item, for every kind of card the same: the watched mark and the number only for the items
 * [watchedIndicator] allows (episodes only, never, no number), progress for videos and books.
 */
fun BaseItemDto.cardBadgeData(watchedIndicator: WatchedIndicatorBehavior): CardBadgeData {
	val userData = userData
	val showWatched = when (watchedIndicator) {
		WatchedIndicatorBehavior.NEVER -> false
		WatchedIndicatorBehavior.EPISODES_ONLY -> type == BaseItemKind.EPISODE
		else -> true
	}
	val played = userData?.played == true
	val isRecording = timerId != null && (type == BaseItemKind.LIVE_TV_PROGRAM || type == BaseItemKind.PROGRAM)
	return CardBadgeData(
		watched = showWatched && played,
		unplayedCount = if (showWatched && !played && watchedIndicator != WatchedIndicatorBehavior.HIDE_UNWATCHED) {
			userData?.unplayedItemCount?.coerceAtLeast(0) ?: 0
		} else 0,
		favorite = userData?.isFavorite == true,
		progress = if (mediaType in progressMediaTypes) {
			userData?.playedPercentage?.toFloat()?.div(100f)?.coerceIn(0f, 1f)
		} else null,
		recording = when {
			!isRecording -> CardRecording.NONE
			seriesTimerId != null -> CardRecording.SERIES
			else -> CardRecording.SINGLE
		},
	)
}
