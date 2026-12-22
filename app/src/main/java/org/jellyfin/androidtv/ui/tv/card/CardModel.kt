package org.jellyfin.androidtv.ui.tv.card

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import java.util.UUID

/**
 * Everything a Compose card shows, computed once off the main thread (see [CardModelFactory]). Only plain values, so a
 * card that gets an equal model again is skipped by Compose, and a card never reads settings, flows or the item itself.
 */
@Immutable
data class CardModel(
	/** Unique within one list: the key of the lazy layout. */
	val key: String,
	val itemId: UUID?,
	val title: String?,
	val subtitle: String?,
	/** Final image URL including the size, null shows [iconRes] or [buttonImageRes]. */
	val imageUrl: String?,
	val blurHash: String?,
	val widthDp: Float,
	val heightDp: Float,
	@DrawableRes val iconRes: Int,
	@DrawableRes val buttonImageRes: Int? = null,
	/** Show the whole image (channel logos) instead of cropping it to the card. */
	val fit: Boolean = false,
	/** Title and subtitle below the card (rows) instead of a title on the card (grids). */
	val preview: Boolean = false,
	/** Show the title on the card while it is focused (grids). */
	val overlayTitle: Boolean = false,
	val favorite: Boolean = false,
	val recording: CardRecording = CardRecording.NONE,
	/** Watched mark, already filtered by the watched indicator setting. */
	val watched: Boolean = false,
	/** Number of unwatched episodes, already filtered by the watched indicator setting; 0 shows nothing. */
	val unplayedCount: Int = 0,
	/** Saved progress 0..1 for videos and books. */
	val progress: Float? = null,
	/** The card can show live progress while its item plays. */
	val liveProgress: Boolean = false,
	/** Accept PLAY to start (or open the play menu): items, channels, programs, recordings. */
	val playable: Boolean = false,
)

enum class CardRecording { NONE, SINGLE, SERIES }
