package org.jellyfin.androidtv.ui.tv.card

import androidx.annotation.StringRes
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.util.apiclient.JellyfinImage
import org.jellyfin.androidtv.util.apiclient.itemBackdropImages
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.androidtv.util.apiclient.parentBackdropImages
import org.jellyfin.androidtv.util.apiclient.parentImages
import org.jellyfin.androidtv.util.apiclient.seriesPrimaryImage
import org.jellyfin.androidtv.util.apiclient.seriesThumbImage
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType

/** The shape the user wants for the covers of films, series and their episodes. */
enum class CardShape(@StringRes val nameRes: Int) {
	/** What the row shows by itself. */
	AUTO(R.string.pref_card_shape_auto),
	POSTER(R.string.pref_card_shape_poster),
	LANDSCAPE(R.string.pref_card_shape_landscape),
}

private val shapedKinds = setOf(
	BaseItemKind.MOVIE,
	BaseItemKind.SERIES,
	BaseItemKind.SEASON,
	BaseItemKind.EPISODE,
	BaseItemKind.BOX_SET,
)

/** Music, photos and folders have only the shape of their own picture. */
fun BaseItemDto.hasShape(shape: CardShape): Boolean = shape != CardShape.AUTO && type in shapedKinds

/** The picture that suits [shape] best; one of the other shape is cut to it when the item has nothing else. */
fun BaseItemDto.shapedImage(shape: CardShape, preferSeries: Boolean): JellyfinImage? {
	val own = itemImages[ImageType.PRIMARY]
	val episode = type == BaseItemKind.EPISODE
	val seriesThumb = parentImages[ImageType.THUMB] ?: seriesThumbImage
	return when (shape) {
		CardShape.AUTO -> own
		CardShape.POSTER -> if (episode) seriesPrimaryImage ?: own else own ?: seriesPrimaryImage
		CardShape.LANDSCAPE -> when {
			// The picture of an episode is a landscape one itself
			episode && !preferSeries -> own ?: seriesThumb
			episode -> seriesThumb ?: own
			else -> itemImages[ImageType.THUMB]
				?: itemBackdropImages.firstOrNull()
				?: seriesThumb
				?: parentBackdropImages.firstOrNull()
				?: own
		}
	}
}
