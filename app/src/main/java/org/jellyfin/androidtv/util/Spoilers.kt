package org.jellyfin.androidtv.util

import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.util.apiclient.JellyfinImage
import org.jellyfin.androidtv.util.apiclient.parentBackdropImages
import org.jellyfin.androidtv.util.apiclient.parentImages
import org.jellyfin.androidtv.util.apiclient.seriesPrimaryImage
import org.jellyfin.androidtv.util.apiclient.seriesThumbImage
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType

/** Picture and description of this item can give the story away: an episode that was not watched to its end. */
val BaseItemDto.isSpoiler: Boolean
	get() = type == BaseItemKind.EPISODE && userData?.played != true

/** Whether picture and description of [item] stay hidden, as the spoiler setting says. */
fun UserPreferences.hidesSpoilersOf(item: BaseItemDto?): Boolean =
	item != null && item.isSpoiler && this[UserPreferences.hideSpoilers]

/** A picture of the series for a card of an episode, in the card's shape first; null when the series has none. */
fun BaseItemDto.spoilerFreeImage(wide: Boolean): JellyfinImage? {
	val landscape = parentImages[ImageType.THUMB] ?: seriesThumbImage ?: parentBackdropImages.firstOrNull()
	val portrait = seriesPrimaryImage
	return if (wide) landscape ?: portrait else portrait ?: landscape
}
