package org.jellyfin.androidtv.util.sdk

import android.content.Context
import android.widget.Toast
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.playback.OpenVideoPlayers
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.PlaybackLauncher
import org.jellyfin.androidtv.ui.playback.VideoParts
import org.jellyfin.androidtv.ui.tv.details.resumePosition
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.apiclient.Response
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.instantMixApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.videosApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.extensions.inWholeTicks
import org.jellyfin.sdk.model.extensions.ticks
import timber.log.Timber
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Where to start in the [found] titles when [index] of the [requested] ones is asked for: at that title, or at the first one
 * when it is missing. Null when there is nothing to play: the server leaves out titles it does not know, and asked for none it
 * answers with the libraries.
 */
internal fun startIndexOf(requested: List<UUID>, found: List<UUID>, index: Int?): Int? {
	if (requested.isEmpty() || found.isEmpty()) return null
	return found.indexOf(requested.getOrNull(index ?: 0)).coerceAtLeast(0)
}

/** The server counts a title as not begun before this much of it, and as watched after [END_PERCENT]. */
private const val BEGINNING_PERCENT = 5
private const val END_PERCENT = 90

/** The title with [position] to go on from, as the server would have it; a channel has none. */
fun BaseItemDto.stoppedAt(position: Duration): BaseItemDto {
	if (type == BaseItemKind.TV_CHANNEL) return this
	val runtime = runTimeTicks?.ticks ?: Duration.ZERO
	val counts = runtime == Duration.ZERO || position in runtime * BEGINNING_PERCENT / 100..runtime * END_PERCENT / 100
	return copy(userData = userData?.copy(playbackPositionTicks = if (counts) position.inWholeTicks else 0))
}

class SdkPlaybackHelper(
	private val api: ApiClient,
	private val userPreferences: UserPreferences,
	private val playbackLauncher: PlaybackLauncher,
	private val openVideoPlayers: OpenVideoPlayers,
	private val navigationRepository: NavigationRepository,
	private val videoParts: VideoParts,
	private val dataRefreshService: DataRefreshService,
) : PlaybackHelper {
	companion object {
		const val ITEM_QUERY_LIMIT = 500
	}

	private val introsAhead = IntrosAhead(
		owner = { "${api.baseUrl} ${api.accessToken}" },
		load = { id -> api.userLibraryApi.getIntros(id).content.items },
	)

	override fun prepare(context: Context, item: BaseItemDto) {
		if (!userPreferences[UserPreferences.cinemaModeEnabled] || !introsBefore(item, preroll)) return
		introsAhead.prepare(getScope(context), item.id)
	}

	override fun getItemsToPlay(
		context: Context,
		mainItem: BaseItemDto,
		allowIntros: Boolean,
		shuffle: Boolean,
		outerResponse: Response<List<BaseItemDto>>,
		unwatchedOnly: Boolean,
	) {
		getScope(context).launch {
			runCatching {
				val items = getItems(mainItem, allowIntros, shuffle, unwatchedOnly)
				if (items.isEmpty() && !mainItem.mediaSources.isNullOrEmpty()) listOf(mainItem)
				else items
			}.fold(
				onSuccess = { items -> outerResponse.onResponse(items) },
				onFailure = { exception ->
					when (exception) {
						is Exception -> outerResponse.onError(exception)
						else -> outerResponse.onError(Exception(exception))
					}
				}
			)
		}
	}

	private suspend fun getItems(
		mainItem: BaseItemDto,
		allowIntros: Boolean,
		shuffle: Boolean,
		unwatchedOnly: Boolean,
	): List<BaseItemDto> = withContext(Dispatchers.IO) {
		val titles = if (unwatchedOnly) getUnwatched(mainItem, shuffle) else getTitles(mainItem, allowIntros, shuffle)
		titles.withParts(::getParts)
	}

	/** What is left to watch of a series, a season, a collection, a list or a folder. */
	private suspend fun getUnwatched(mainItem: BaseItemDto, shuffle: Boolean): List<BaseItemDto> =
		api.itemsApi.getItems(
			parentId = mainItem.id,
			isMissing = false,
			includeItemTypes = listOf(BaseItemKind.EPISODE, BaseItemKind.MOVIE, BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO),
			filters = listOf(ItemFilter.IS_UNPLAYED, ItemFilter.IS_NOT_FOLDER),
			sortBy = if (shuffle) listOf(ItemSortBy.RANDOM) else null,
			recursive = true,
			limit = ITEM_QUERY_LIMIT,
			fields = ItemRepository.itemFields,
		).content.items.filter { it.userData?.played != true }

	private suspend fun getTitles(mainItem: BaseItemDto, allowIntros: Boolean, shuffle: Boolean): List<BaseItemDto> =
		when (mainItem.type) {
			BaseItemKind.EPISODE -> {
				val seriesId = mainItem.seriesId
				if (userPreferences[UserPreferences.mediaQueuingEnabled] && seriesId != null) {
					episodeQueue(mainItem) { start ->
						val response by api.tvShowsApi.getEpisodes(
							seriesId = seriesId,
							startItemId = start,
							isMissing = false,
							limit = ITEM_QUERY_LIMIT,
							fields = ItemRepository.itemFields
						)

						response.items
					}
				} else {
					listOf(mainItem)
				}
			}

			BaseItemKind.SERIES -> {
				val response by api.tvShowsApi.getEpisodes(
					seriesId = mainItem.id,
					isMissing = false,
					sortBy = if (shuffle) ItemSortBy.RANDOM else ItemSortBy.SORT_NAME,
					limit = ITEM_QUERY_LIMIT,
					fields = ItemRepository.itemFields,
				)
				response.items
			}

			BaseItemKind.SEASON -> {
				val response by api.tvShowsApi.getEpisodes(
					seriesId = requireNotNull(mainItem.seriesId),
					seasonId = mainItem.id,
					isMissing = false,
					sortBy = if (shuffle) ItemSortBy.RANDOM else ItemSortBy.SORT_NAME,
					limit = ITEM_QUERY_LIMIT,
					fields = ItemRepository.itemFields,
				)
				response.items
			}

			BaseItemKind.FOLDER -> {
				val response by api.itemsApi.getItems(
					parentId = mainItem.id,
					isMissing = false,
					includeItemTypes = listOf(
						BaseItemKind.EPISODE,
						BaseItemKind.MOVIE,
						BaseItemKind.VIDEO
					),
					sortBy = if (shuffle) listOf(ItemSortBy.RANDOM) else listOf(ItemSortBy.SORT_NAME),
					recursive = true,
					limit = ITEM_QUERY_LIMIT,
					fields = ItemRepository.itemFields
				)

				response.items
			}

			BaseItemKind.BOX_SET -> {
				val response by api.itemsApi.getItems(
					parentId = mainItem.id,
					isMissing = false,
					includeItemTypes = listOf(
						BaseItemKind.EPISODE,
						BaseItemKind.MOVIE,
						BaseItemKind.VIDEO
					),
					sortBy = if (shuffle) listOf(ItemSortBy.RANDOM) else null,
					recursive = true,
					limit = ITEM_QUERY_LIMIT,
					fields = ItemRepository.itemFields
				)

				response.items
			}

			BaseItemKind.MUSIC_ALBUM -> {
				val response by api.itemsApi.getItems(
					isMissing = false,
					mediaTypes = listOf(MediaType.AUDIO),
					filters = listOf(ItemFilter.IS_NOT_FOLDER),
					sortBy = if (shuffle) listOf(ItemSortBy.RANDOM) else listOf(
						ItemSortBy.ALBUM,
						ItemSortBy.PARENT_INDEX_NUMBER,
						ItemSortBy.INDEX_NUMBER,
						ItemSortBy.SORT_NAME
					),
					recursive = true,
					limit = ITEM_QUERY_LIMIT,
					fields = ItemRepository.itemFields,
					// Not albumIds: the server goes by the name then and adds audio books and albums called the same
					parentId = mainItem.id,
					includeItemTypes = setOf(BaseItemKind.AUDIO),
				)

				response.items
			}

			BaseItemKind.MUSIC_ARTIST -> {
				val response by api.itemsApi.getItems(
					isMissing = false,
					mediaTypes = listOf(MediaType.AUDIO),
					filters = listOf(ItemFilter.IS_NOT_FOLDER),
					sortBy = if (shuffle) listOf(ItemSortBy.RANDOM) else listOf(
						ItemSortBy.ALBUM,
						ItemSortBy.PARENT_INDEX_NUMBER,
						ItemSortBy.INDEX_NUMBER,
						ItemSortBy.SORT_NAME
					),
					recursive = true,
					limit = ITEM_QUERY_LIMIT,
					fields = ItemRepository.itemFields,
					artistIds = listOf(mainItem.id)
				)

				response.items
			}

			BaseItemKind.PLAYLIST -> {
				val response by api.itemsApi.getItems(
					parentId = mainItem.id,
					isMissing = false,
					sortBy = if (shuffle) listOf(ItemSortBy.RANDOM) else null,
					recursive = true,
					limit = ITEM_QUERY_LIMIT,
					fields = ItemRepository.itemFields
				)

				response.items
			}

			BaseItemKind.PROGRAM -> {
				val parentId = requireNotNull(mainItem.parentId)
				val channel by api.userLibraryApi.getItem(parentId)
				val channelWithProgramMetadata = channel.copy(
					premiereDate = mainItem.premiereDate,
					endDate = mainItem.endDate,
					officialRating = mainItem.officialRating,
					runTimeTicks = mainItem.runTimeTicks,
				)

				listOf(channelWithProgramMetadata)
			}

			BaseItemKind.TV_CHANNEL -> {
				val channel by api.liveTvApi.getChannel(mainItem.id)
				val currentProgram = channel.currentProgram
				if (currentProgram != null) {
					val channelWithCurrentProgramMetadata = channel.copy(
						premiereDate = currentProgram.premiereDate,
						endDate = currentProgram.endDate,
						officialRating = currentProgram.officialRating,
						runTimeTicks = currentProgram.runTimeTicks,
					)
					listOf(channelWithCurrentProgramMetadata)
				} else {
					listOf(channel)
				}
			}

			else -> {
				val addIntros = allowIntros && userPreferences[UserPreferences.cinemaModeEnabled]

				if (addIntros) {
					val intros = runCatching { introsAhead.take(mainItem.id) }.getOrNull()
						.orEmpty()
						// Force the type to be trailer as the legacy playback UI uses it to determine if it should show the next up screen
						.map { it.copy(type = BaseItemKind.TRAILER) }

					intros + mainItem
				} else {
					listOf(mainItem)
				}
			}
		}

	override suspend fun withParts(items: List<BaseItemDto>): List<BaseItemDto> =
		if (items.none { it.hasParts }) items else withContext(Dispatchers.IO) { items.withParts(::getParts) }

	private suspend fun getParts(item: BaseItemDto): List<BaseItemDto> {
		val response by api.videosApi.getAdditionalPart(item.id)
		return response.items.also(videoParts::add)
	}

	private val preroll get() = (userPreferences[UserPreferences.resumeSubtractDuration].toIntOrNull() ?: 0).seconds

	override fun retrieveAndPlay(itemId: UUID, shuffle: Boolean, context: Context, fromBeginning: Boolean, unwatchedOnly: Boolean) {
		launchPlayback(context) {
			// Just stopped: the server may not know where yet
			if (!fromBeginning) dataRefreshService.awaitPlaybackReported()
			val asked = Instant.now()
			val item = withContext(Dispatchers.IO) {
				val response by api.userLibraryApi.getItem(itemId)
				dataRefreshService.withOwnPosition(response, asked)
			}

			val pos = if (fromBeginning) Duration.ZERO else resumePosition(item, preroll)
			val items = getItems(item, if (fromBeginning) item.type == BaseItemKind.MOVIE else introsBefore(item, preroll), shuffle, unwatchedOnly)
			if (items.isEmpty()) {
				Toast.makeText(context, R.string.msg_no_playable_items, Toast.LENGTH_LONG).show()
				return@launchPlayback null
			}

			return@launchPlayback { playbackLauncher.launch(context, items, pos.inWholeMilliseconds.toInt(), openVideoPlayers.any, 0, shuffle) }
		}
	}

	override fun retrieveAndPlay(itemIds: List<UUID>, shuffle: Boolean, position: Long?, index: Int?, context: Context) {
		launchPlayback(context) {
			val asked = Instant.now()
			val items = withContext(Dispatchers.IO) {
				api.itemsById(idsToPlay(itemIds, index, ITEM_QUERY_LIMIT)).withParts(::getParts)
			}

			// A title deleted or hidden from the user is missing in the answer
			val startIndex = startIndexOf(itemIds, items.map { it.id }, index)
			if (startIndex == null) {
				Timber.w("Nothing to play: none of the ${itemIds.size} items was found")
				Toast.makeText(context, R.string.msg_no_playable_items, Toast.LENGTH_LONG).show()
				return@launchPlayback null
			}

			val pos = position?.ticks ?: resumePosition(dataRefreshService.withOwnPosition(items[startIndex], asked), preroll)

			return@launchPlayback { playbackLauncher.launch(context, items, pos.inWholeMilliseconds.toInt(), openVideoPlayers.any, startIndex, shuffle) }
		}
	}

	override fun playInstantMix(context: Context, item: BaseItemDto) {
		launchPlayback(context) {
			val response = withContext(Dispatchers.IO) {
				api.instantMixApi.getInstantMixFromItem(
					itemId = item.id,
					fields = ItemRepository.itemFields
				).content
			}

			val items = response.items
			if (items.isEmpty()) {
				Toast.makeText(context, R.string.msg_no_playable_items, Toast.LENGTH_LONG).show()
				return@launchPlayback null
			}
			return@launchPlayback { playbackLauncher.launch(context, items) }
		}
	}

	/**
	 * Loads what to play with [prepare] and starts it. Asked for on a page (an activity as [context]) it only starts while the
	 * user is still there: with a slow server the player would open over the page they went on to.
	 */
	// The scopes have no exception handler: an item gone or a server out of reach would end the app
	private fun launchPlayback(context: Context, prepare: suspend CoroutineScope.() -> (() -> Unit)?) = getScope(context).launch {
		fun page() = navigationRepository.backStack.value.last().id
		val page = page()
		try {
			val start = prepare() ?: return@launch
			if (context is LifecycleOwner && page() != page) Timber.i("Not starting playback, the page was left")
			else start()
		} catch (err: ApiClientException) {
			Timber.w(err, "Unable to start playback")
			Toast.makeText(context, R.string.msg_cannot_play, Toast.LENGTH_LONG).show()
		}
	}

	private fun getScope(context: Context? = null) = when (context) {
		is LifecycleOwner -> context.lifecycleScope
		else -> ProcessLifecycleOwner.get().lifecycleScope
	}
}

/** Older ones are asked for again: the server chooses them anew each time, and its settings may have changed. */
private val INTROS_MAX_AGE = 5.minutes

/**
 * The intros of the film whose page is open, asked for before it is played: the start would wait for the answer otherwise.
 * Each answer is good for one start.
 */
internal class IntrosAhead(
	/** Names the server and user signed in. */
	private val owner: () -> String,
	private val clock: TimeSource = TimeSource.Monotonic,
	private val load: suspend (UUID) -> List<BaseItemDto>,
) {
	private class Asked(val id: UUID, val owner: String, val at: TimeMark, val answer: Deferred<Result<List<BaseItemDto>>>)

	private val asked = AtomicReference<Asked?>()

	private fun Asked.isFor(id: UUID) = this.id == id && owner == this@IntrosAhead.owner() && at.elapsedNow() < INTROS_MAX_AGE

	fun prepare(scope: CoroutineScope, id: UUID) {
		if (asked.get()?.isFor(id) == true) return
		asked.set(Asked(id, owner(), clock.markNow(), scope.async(Dispatchers.IO) { runCatching { load(id) } }))
	}

	suspend fun take(id: UUID): List<BaseItemDto> {
		val ahead = asked.getAndSet(null)?.takeIf { it.isFor(id) }
		// Asked for in vain, or the page it was asked for is gone: once more
		return ahead?.let { runCatching { it.answer.await().getOrThrow() }.getOrNull() } ?: load(id)
	}
}

/** Intros only before films that start at the beginning, also when the [preroll] leads back there. */
internal fun introsBefore(item: BaseItemDto, preroll: Duration): Boolean =
	item.type == BaseItemKind.MOVIE && resumePosition(item, preroll) == Duration.ZERO
