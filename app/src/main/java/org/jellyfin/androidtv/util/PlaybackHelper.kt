package org.jellyfin.androidtv.util

import android.content.Context
import org.jellyfin.androidtv.util.apiclient.Response
import org.jellyfin.sdk.model.api.BaseItemDto
import java.util.UUID

interface PlaybackHelper {
	fun getItemsToPlay(
		context: Context,
		mainItem: BaseItemDto,
		allowIntros: Boolean,
		shuffle: Boolean,
		outerResponse: Response<List<BaseItemDto>>,
		/** Leaves out what was watched, in a series, a season, a collection or a list. */
		unwatchedOnly: Boolean = false,
	)

	/** Asks ahead for what the server says before [item], shown to the user now, can start. */
	fun prepare(context: Context, item: BaseItemDto)

	/** Plays from the saved position, if there is one and not [fromBeginning]. */
	fun retrieveAndPlay(itemId: UUID, shuffle: Boolean, context: Context, fromBeginning: Boolean = false, unwatchedOnly: Boolean = false)

	fun retrieveAndPlay(itemIds: List<UUID>, shuffle: Boolean, position: Long?, index: Int?, context: Context)

	/** These videos, each followed by its further files: whoever hands titles to the player itself asks here before. */
	suspend fun withParts(items: List<BaseItemDto>): List<BaseItemDto>

	fun playInstantMix(context: Context, item: BaseItemDto)
}
