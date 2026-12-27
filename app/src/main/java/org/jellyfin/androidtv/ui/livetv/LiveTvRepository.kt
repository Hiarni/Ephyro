package org.jellyfin.androidtv.ui.livetv

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.preference.LiveTvPreferences
import org.jellyfin.androidtv.preference.SystemPreferences
import org.jellyfin.androidtv.preference.constant.LiveTvChannelOrder
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.UserItemDataDto
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import timber.log.Timber
import java.time.LocalDateTime
import java.util.UUID

/**
 * Channels whose programs are asked for in one request. With more the address gets too long for many servers and
 * proxies.
 */
const val PROGRAM_CHANNEL_BATCH = 75

private const val HALF_HOUR = 30

/** How the server sorts the channels. */
data class ChannelSorting(val byLastPlayed: Boolean, val favoritesFirst: Boolean) {
	constructor(preferences: LiveTvPreferences) : this(
		byLastPlayed = LiveTvChannelOrder.fromString(preferences[LiveTvPreferences.channelOrder]) == LiveTvChannelOrder.LAST_PLAYED,
		favoritesFirst = preferences[LiveTvPreferences.favsAtTop],
	)
}

/** What live TV asks of the server; every call fails with an exception. */
interface LiveTvServer {
	suspend fun channels(sorting: ChannelSorting): List<BaseItemDto>

	/** The programs of [channels] that end after [minEnd] and start before [maxStart], by start. */
	suspend fun programs(channels: List<UUID>, minEnd: LocalDateTime, maxStart: LocalDateTime): List<BaseItemDto>
}

class ApiLiveTvServer(private val api: ApiClient) : LiveTvServer {
	override suspend fun channels(sorting: ChannelSorting) = withContext(Dispatchers.IO) {
		api.liveTvApi.getLiveTvChannels(
			addCurrentProgram = true,
			enableFavoriteSorting = sorting.favoritesFirst,
			sortBy = setOf(if (sorting.byLastPlayed) ItemSortBy.DATE_PLAYED else ItemSortBy.SORT_NAME),
			sortOrder = if (sorting.byLastPlayed) SortOrder.DESCENDING else SortOrder.ASCENDING,
		).content.items
	}

	override suspend fun programs(channels: List<UUID>, minEnd: LocalDateTime, maxStart: LocalDateTime) = withContext(Dispatchers.IO) {
		api.liveTvApi.getLiveTvPrograms(
			channelIds = channels,
			enableImages = false,
			sortBy = setOf(ItemSortBy.START_DATE),
			maxStartDate = maxStart,
			minEndDate = minEnd,
		).content.items
	}
}

/** The channels of the user, shared by the guide and the player, and the way to their programs. */
class LiveTvRepository(
	private val server: LiveTvServer,
	private val systemPreferences: SystemPreferences,
	private val sorting: () -> ChannelSorting,
) {
	private val _channels = MutableStateFlow<List<BaseItemDto>>(emptyList())

	/** Empty until they were loaded once. */
	val channels: StateFlow<List<BaseItemDto>> = _channels.asStateFlow()

	/**
	 * Raised when the order of the channels or the planned recordings may have changed. The guide compares it with the one it
	 * loaded at: the players load the channels too, and must not use up what the guide still has to do.
	 */
	var changes = 0
		private set

	/** Counts the users: an answer for the one before must not reach the next. */
	private var session = 0

	val lastChannel: UUID? get() = systemPreferences[SystemPreferences.liveTvLastChannel].toUUIDOrNull()
	val previousChannel: UUID? get() = systemPreferences[SystemPreferences.liveTvPrevChannel].toUUIDOrNull()

	fun indexOf(id: UUID?): Int = _channels.value.indexOfFirst { it.id == id }

	fun channel(id: UUID?): BaseItemDto? = _channels.value.firstOrNull { it.id == id }

	/** The channel with [id] is being watched. */
	fun watched(id: UUID, at: LocalDateTime = LocalDateTime.now()) {
		val history = LiveTvChannelHistory(
			last = systemPreferences[SystemPreferences.liveTvLastChannel],
			previous = systemPreferences[SystemPreferences.liveTvPrevChannel],
		)
		val watched = history.watch(id.toString())
		if (watched != history) {
			systemPreferences[SystemPreferences.liveTvPrevChannel] = watched.previous
			systemPreferences[SystemPreferences.liveTvLastChannel] = watched.last
			if (sorting().byLastPlayed) invalidate()
		}
		channel(id)?.userData?.let { patch(id, it.copy(lastPlayedDate = at)) }
	}

	fun patch(id: UUID, userData: UserItemDataDto) {
		_channels.value = _channels.value.map { if (it.id == id) it.copy(userData = userData) else it }
	}

	fun invalidate() {
		changes++
	}

	/** Forgets everything of the previous user: another one may see other channels. */
	fun clear() {
		session++
		_channels.value = emptyList()
	}

	/** False when the server does not answer; the channels known so far stay. */
	suspend fun loadChannels(): Boolean {
		val session = session
		val loaded = attempt("the channels") { server.channels(sorting()) }
		if (session != this.session || loaded == null) return false
		_channels.value = loaded
		return true
	}

	/**
	 * What runs on [channels] from [start] to [end], by channel. The channels go to the server in one request: at most
	 * [PROGRAM_CHANNEL_BATCH]. Null when it does not answer.
	 */
	suspend fun loadPrograms(channels: List<UUID>, start: LocalDateTime, end: LocalDateTime): Map<UUID, List<BaseItemDto>>? {
		if (channels.isEmpty()) return emptyMap()
		// Rounded, so the server can answer the same question from its cache
		val rounded = start.withMinute(start.minute / HALF_HOUR * HALF_HOUR).withSecond(0).withNano(0)
		val programs = attempt("the programs") { server.programs(channels, rounded, end.minusSeconds(1)) } ?: return null
		return programs
			.filter { it.channelId != null && it.endDate?.isAfter(start) != false }
			.groupBy { requireNotNull(it.channelId) }
	}

	private suspend fun <T : Any> attempt(name: String, request: suspend () -> T): T? = try {
		request()
	} catch (error: CancellationException) {
		throw error
	} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
		Timber.w(error, "Unable to load %s of live TV", name)
		null
	}
}
