package org.jellyfin.androidtv.ui.base.badge

import androidx.compose.runtime.Immutable
import org.jellyfin.androidtv.ui.tv.card.CardRecording
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType

private val progressMediaTypes = setOf(MediaType.VIDEO, MediaType.BOOK)

/**
 * What one card has to show besides its cover: the watched mark or the number of unwatched episodes, the favourite heart,
 * the saved progress (null: none) and a recording. Whether and how each shows is up to the shared [CardBadgeLook], for
 * each [category] on its own.
 */
@Immutable
data class CardBadgeData(
	val watched: Boolean = false,
	val category: CardBadgeCategory? = null,
	val unplayedCount: Int = 0,
	val favorite: Boolean = false,
	val progress: Float? = null,
	val recording: CardRecording = CardRecording.NONE,
)

/**
 * The badges of this item, for every kind of card the same; progress for videos and books. [category] is given for items
 * that don't tell themselves: the server sends recordings as movies, episodes and videos.
 */
fun BaseItemDto.cardBadgeData(category: CardBadgeCategory? = CardBadgeCategory.of(type, mediaType)): CardBadgeData {
	val userData = userData
	val played = userData?.played == true
	val isRecording = timerId != null && (type == BaseItemKind.LIVE_TV_PROGRAM || type == BaseItemKind.PROGRAM)
	return CardBadgeData(
		watched = played,
		category = category,
		unplayedCount = if (played) 0 else userData?.unplayedItemCount?.coerceAtLeast(0) ?: 0,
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
