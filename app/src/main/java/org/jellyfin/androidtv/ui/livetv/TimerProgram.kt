package org.jellyfin.androidtv.ui.livetv

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import org.jellyfin.sdk.model.api.TimerInfoDto
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import java.util.UUID

/** The program [this] timer records, made from the timer itself when the guide does not know it (anymore). */
fun TimerInfoDto.toProgram(): BaseItemDto? {
	val program = programInfo ?: BaseItemDto(
		id = id?.toUUIDOrNull() ?: return null,
		channelId = channelId,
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

/**
 * The recording of one broadcast from the server's defaults for it. The server asks for the service that records and
 * takes channel, times and texts from here: without them it refuses the recording.
 */
fun createProgramTimerInfo(
	programId: UUID,
	options: SeriesTimerInfoDto,
) = TimerInfoDto(
	programId = programId.toString(),
	externalProgramId = options.externalProgramId,
	serviceName = options.serviceName,
	channelId = options.channelId,
	channelName = options.channelName,
	externalChannelId = options.externalChannelId,
	name = options.name,
	overview = options.overview,
	startDate = options.startDate,
	endDate = options.endDate,
	priority = options.priority,
	prePaddingSeconds = options.prePaddingSeconds,
	postPaddingSeconds = options.postPaddingSeconds,
	isPrePaddingRequired = options.isPrePaddingRequired,
	isPostPaddingRequired = options.isPostPaddingRequired,
)
