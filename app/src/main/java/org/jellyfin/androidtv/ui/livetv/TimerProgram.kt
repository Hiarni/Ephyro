package org.jellyfin.androidtv.ui.livetv

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.TimerInfoDto
import org.jellyfin.sdk.model.serializer.toUUIDOrNull

/** The program [this] timer records, made from the timer itself when the guide does not know it (anymore). */
fun TimerInfoDto.toProgram(): BaseItemDto? {
	val program = programInfo ?: BaseItemDto(
		id = id?.toUUIDOrNull() ?: return null,
		channelName = channelName,
		name = name.orEmpty(),
		type = BaseItemKind.PROGRAM,
		mediaType = MediaType.UNKNOWN,
		timerId = id,
		seriesTimerId = seriesTimerId,
		startDate = startDate,
		endDate = endDate,
	)
	return program.copy(locationType = LocationType.VIRTUAL)
}
