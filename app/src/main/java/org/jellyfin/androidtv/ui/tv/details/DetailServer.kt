package org.jellyfin.androidtv.ui.tv.details

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.browsing.BrowsingUtils
import org.jellyfin.androidtv.ui.livetv.LiveTvRepository
import org.jellyfin.androidtv.ui.livetv.createProgramTimerInfo
import org.jellyfin.playback.jellyfin.mediastream.createPlaybackInfoDto
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.api.client.extensions.mediaInfoApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.TranscodePolicy
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import org.jellyfin.sdk.model.api.TimerInfoDto
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.util.UUID

/** What a details page asks of the server; every call fails with an exception. */
@Suppress("TooManyFunctions")
interface DetailServer {
	suspend fun item(id: UUID): BaseItemDto

	/** What is on the channel [id] now, null when the guide does not know. */
	suspend fun currentProgram(id: UUID): BaseItemDto?
	suspend fun program(id: UUID): BaseItemDto
	suspend fun nextUp(series: UUID): BaseItemDto?
	suspend fun seasons(series: UUID): List<BaseItemDto>
	suspend fun previousEpisode(series: UUID, episode: UUID): UUID?
	suspend fun localTrailers(id: UUID): List<BaseItemDto>
	suspend fun setFavorite(id: UUID, favorite: Boolean): UserItemDataDto
	suspend fun setWatchlist(id: UUID, marked: Boolean): UserItemDataDto
	suspend fun setPlayed(id: UUID, played: Boolean): UserItemDataDto
	suspend fun delete(id: UUID)

	/** How this device would play the file [source] of [item]; null when the server says nothing about it. */
	suspend fun playback(item: BaseItemDto, source: String): FilePlayback?

	suspend fun seriesTimer(id: String): SeriesTimerInfoDto

	/** The planned recordings of a series. */
	suspend fun timers(seriesTimer: String): List<TimerInfoDto>
	suspend fun record(program: UUID)
	suspend fun recordSeries(program: UUID)
	suspend fun cancelTimer(id: String)
	suspend fun cancelSeriesTimer(id: String)
	suspend fun saveSeriesTimer(timer: SeriesTimerInfoDto)
}

@Suppress("TooManyFunctions")
class ApiDetailServer(
	private val api: ApiClient,
	private val mutations: ItemMutationRepository,
	private val liveTv: LiveTvRepository,
	/** What this device plays with the settings of now. */
	private val deviceProfile: () -> DeviceProfile,
	private val playbackOptions: (BaseItemDto) -> StreamOptions,
) : DetailServer {
	private suspend fun <T> io(request: suspend () -> T): T = withContext(Dispatchers.IO) { request() }

	override suspend fun item(id: UUID) = io { api.userLibraryApi.getItem(id).content }
	override suspend fun currentProgram(id: UUID) = io { api.liveTvApi.getChannel(id).content.currentProgram }
	override suspend fun program(id: UUID) = io { api.liveTvApi.getProgram(id.toString()).content }

	override suspend fun nextUp(series: UUID) = io {
		api.tvShowsApi.getNextUp(seriesId = series, fields = ItemRepository.itemFields, limit = 1).content.items.firstOrNull()
	}

	override suspend fun seasons(series: UUID) =
		io { api.tvShowsApi.getSeasons(BrowsingUtils.createSeasonsRequest(series)).content.items }

	override suspend fun previousEpisode(series: UUID, episode: UUID) = io {
		val siblings = api.tvShowsApi.getEpisodes(seriesId = series, adjacentTo = episode).content.items
		siblings.getOrNull(siblings.indexOfFirst { it.id == episode } - 1)?.id
	}

	override suspend fun localTrailers(id: UUID) = io { api.userLibraryApi.getLocalTrailers(id).content }
	override suspend fun setFavorite(id: UUID, favorite: Boolean) = mutations.setFavorite(id, favorite)
	override suspend fun setWatchlist(id: UUID, marked: Boolean) = mutations.setWatchlist(id, marked)
	override suspend fun setPlayed(id: UUID, played: Boolean) = mutations.setPlayed(id, played)

	override suspend fun delete(id: UUID) {
		io { api.libraryApi.deleteItem(id) }
	}

	override suspend fun playback(item: BaseItemDto, source: String) = io {
		// Asked like the player does, but nothing is opened or started
		val options = playbackOptions(item)
		val request = createPlaybackInfoDto(item, options, source, deviceProfile()).copy(autoOpenLiveStream = false)
		val answer = api.mediaInfoApi.getPostedPlaybackInfo(itemId = item.id, data = request).content
		if (answer.errorCode != null) FilePlayback(FilePlaybackMethod.IMPOSSIBLE)
		else answer.mediaSources.firstOrNull { it.id == source }?.let {
			FilePlayback.of(it, bySetting = options.transcodePolicy == TranscodePolicy.ALWAYS)
		}
	}

	override suspend fun seriesTimer(id: String) = io { api.liveTvApi.getSeriesTimer(id).content }
	override suspend fun timers(seriesTimer: String) = io { api.liveTvApi.getTimers(seriesTimerId = seriesTimer).content.items }

	override suspend fun record(program: UUID) {
		io { api.liveTvApi.createTimer(createProgramTimerInfo(program, defaults(program))) }
		liveTv.invalidate()
	}

	override suspend fun recordSeries(program: UUID) {
		io { api.liveTvApi.createSeriesTimer(defaults(program)) }
		liveTv.invalidate()
	}

	private suspend fun defaults(program: UUID) = api.liveTvApi.getDefaultTimer(program.toString()).content

	override suspend fun cancelTimer(id: String) {
		io { api.liveTvApi.cancelTimer(id) }
		liveTv.invalidate()
	}

	override suspend fun cancelSeriesTimer(id: String) {
		io { api.liveTvApi.cancelSeriesTimer(id) }
		liveTv.invalidate()
	}

	override suspend fun saveSeriesTimer(timer: SeriesTimerInfoDto) {
		io { api.liveTvApi.updateSeriesTimer(requireNotNull(timer.id), timer) }
	}
}
