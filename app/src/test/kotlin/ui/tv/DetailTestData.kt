package org.jellyfin.androidtv.ui.tv

import org.jellyfin.androidtv.ui.itemhandling.ItemTestItems
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaProtocol
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaSourceType
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.util.UUID

const val TICKS_PER_MINUTE = 600_000_000L

fun detailItem(
	type: BaseItemKind,
	name: String = type.name,
	id: UUID = UUID.randomUUID(),
	userData: UserItemDataDto? = detailUserData(),
) = BaseItemDto(id = id, type = type, name = name, userData = userData)

fun detailUserData(
	minutes: Long = 0,
	played: Boolean = false,
	favorite: Boolean = false,
	percentage: Double? = null,
) = ItemTestItems.userData(played = played, favorite = favorite)
	.copy(playbackPositionTicks = minutes * TICKS_PER_MINUTE, playedPercentage = percentage)

fun detailSource(id: String, vararg streams: MediaStream, name: String? = null) = MediaSourceInfo(
	id = id,
	name = name,
	mediaStreams = streams.toList(),
	protocol = MediaProtocol.FILE,
	type = MediaSourceType.DEFAULT,
	isRemote = false,
	readAtNativeFramerate = false,
	ignoreDts = false,
	ignoreIndex = false,
	genPtsInput = false,
	supportsTranscoding = true,
	supportsDirectStream = true,
	supportsDirectPlay = true,
	isInfiniteStream = false,
	requiresOpening = false,
	requiresClosing = false,
	requiresLooping = false,
	supportsProbing = true,
	transcodingSubProtocol = MediaStreamProtocol.HTTP,
	hasSegments = false,
)

fun detailStream(type: MediaStreamType, index: Int = 0, codec: String? = null, isDefault: Boolean = false) = MediaStream(
	type = type,
	index = index,
	codec = codec,
	isDefault = isDefault,
	isInterlaced = false,
	isForced = false,
	isHearingImpaired = false,
	isExternal = false,
	isTextSubtitleStream = false,
	supportsExternalStream = false,
)
