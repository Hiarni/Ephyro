package org.jellyfin.androidtv.ui.itemhandling

import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.util.UUID

/** Items for the menu, key and launch rule tests. */
internal object ItemTestItems {
	fun userData(
		favorite: Boolean = false,
		played: Boolean = false,
		unplayed: Int? = null,
	) = UserItemDataDto(
		unplayedItemCount = unplayed,
		playbackPositionTicks = 0,
		playCount = 0,
		isFavorite = favorite,
		played = played,
		key = "",
		itemId = UUID.randomUUID(),
	)

	fun item(
		type: BaseItemKind,
		folder: Boolean = false,
		children: Int? = null,
		mediaType: MediaType = MediaType.UNKNOWN,
		userData: UserItemDataDto? = userData(),
		channelId: UUID? = null,
		displayPreferencesId: String? = null,
		isPlaceHolder: Boolean? = null,
	) = BaseItemDto(
		id = UUID.randomUUID(),
		type = type,
		isFolder = folder,
		childCount = children,
		mediaType = mediaType,
		userData = userData,
		channelId = channelId,
		displayPreferencesId = displayPreferencesId,
		isPlaceHolder = isPlaceHolder,
	)

	/** A folder the user can play: it has children. */
	fun folder(type: BaseItemKind, mediaType: MediaType = MediaType.UNKNOWN, userData: UserItemDataDto? = userData()) =
		item(type, folder = true, children = 3, mediaType = mediaType, userData = userData)

	fun track() = item(BaseItemKind.AUDIO, mediaType = MediaType.AUDIO)

	fun row(item: BaseItemDto, selectAction: BaseRowItemSelectAction = BaseRowItemSelectAction.ShowDetails) =
		BaseItemDtoBaseRowItem(item, selectAction = selectAction)

	fun queueRow(item: BaseItemDto = track()) = AudioQueueBaseRowItem(QueueEntry().apply { baseItem = item })
}
