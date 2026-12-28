package org.jellyfin.androidtv.ui.tv.card

import androidx.annotation.DrawableRes
import androidx.compose.runtime.Immutable
import java.util.UUID
import org.jellyfin.androidtv.ui.base.badge.CardBadgeData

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
	/** Text of a button in a row; such a card is a coloured field, with [buttonImageRes] behind the text. */
	val buttonText: String? = null,
	/** Show the whole image (channel logos) instead of cropping it to the card. */
	val fit: Boolean = false,
	/** A circle instead of the shape of the covers (people). */
	val round: Boolean = false,
	/** Title and subtitle below the card (rows) instead of a title on the card (grids). */
	val preview: Boolean = false,
	/** The texts of [preview] stand there without the focus too. */
	val previewAlways: Boolean = false,
	/** Show the title on the card while it is focused (grids). */
	val overlayTitle: Boolean = false,
	/** Height in dp of the title that always stands below the card (grids), 0 for none. */
	val titleHeight: Float = 0f,
	/** Watched mark, number of unwatched episodes, favourite, saved progress and recording, drawn as the settings say. */
	val badges: CardBadgeData = CardBadgeData(),
	/** The card can show live progress while its item plays. */
	val liveProgress: Boolean = false,
	/** Accept PLAY to start (or open the play menu): items, channels, programs, recordings. */
	val playable: Boolean = false,
)

enum class CardRecording { NONE, SINGLE, SERIES }
