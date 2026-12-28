package org.jellyfin.playback.jellyfin.playsession

import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import java.util.UUID

/**
 * The server marks what was played to the end as watched by itself. Takes that mark back; an item stopped earlier has none and
 * keeps its position. Only for items that were not watched before, their mark is not from now.
 */
suspend fun ApiClient.withdrawWatchedMark(itemId: UUID) {
	val played = userLibraryApi.getItem(itemId).content.userData?.played == true
	if (played) playStateApi.markUnplayedItem(itemId)
}
