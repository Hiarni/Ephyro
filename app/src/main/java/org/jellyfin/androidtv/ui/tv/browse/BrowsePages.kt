package org.jellyfin.androidtv.ui.tv.browse

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.ChangeTriggerType
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.browsing.BrowsingUtils
import org.jellyfin.androidtv.ui.livetv.toProgram
import org.jellyfin.androidtv.ui.tv.library.alphabetLetters
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.genresApi
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.liveTvApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.TimerInfoDto
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetSimilarItemsRequest
import java.time.LocalDateTime

/** The screens of rows besides home, favorites and search. */
enum class BrowsePage {
	/** Start page of a library: movies, shows, music, live TV. */
	OVERVIEW,
	COLLECTION,

	/** A folder or a season. */
	FOLDER,
	SUGGESTIONS,
	GENRES,
	LETTERS,
	RECORDINGS,
	SCHEDULE,
	SERIES_RECORDINGS,
}

/** Which rows a screen has. */
class BrowseRowsSource(
	/** The rows known without asking the server, null when it has to be asked first. */
	val initial: List<BrowseRowSpec>?,
	/** Rows and items change by themselves (live TV): ask for everything again on the way back. */
	val changing: Boolean = false,
	/** All rows, from the server; null when [initial] are all. */
	val load: (suspend () -> List<BrowseRowSpec>)? = null,
)

/** The rows of every screen as the leanback screens had them: order, requests, page sizes, cards and buttons. */
@Suppress("TooManyFunctions")
object BrowsePages {
	private const val PAGE = 60
	private const val PAGE_FOLDER = 100
	private const val PAGE_SPLIT = 40
	private const val PAGE_CHANNELS = 40
	private const val PAGE_RECORDINGS = 50
	private const val LIMIT_FOLDER = 50
	private const val LIMIT_LATEST = 50
	private const val LIMIT_RECENT_RECORDINGS = 40
	private const val SUGGESTION_ROWS = 8
	private const val SUGGESTION_ITEMS = 7

	private val static = BrowseCardStyle(staticHeight = true)
	private val recording = BrowseCardStyle(staticHeight = true, recordings = true)
	private val latest = BrowseCardStyle(staticHeight = true, preferParentThumb = true, showSeries = true)
	private val nextUp = BrowseCardStyle(staticHeight = true, preferParentThumb = true)
	private val info = BrowseCardStyle(height = BrowseCardStyle.INFO_HEIGHT, showInfo = true)

	private val folderTypes = setOf(
		BaseItemKind.COLLECTION_FOLDER,
		BaseItemKind.FOLDER,
		BaseItemKind.USER_VIEW,
		BaseItemKind.CHANNEL_FOLDER_ITEM,
	)

	/** Folders that do not say how many items they have. */
	private val uncountedTypes = setOf(
		BaseItemKind.CHANNEL,
		BaseItemKind.CHANNEL_FOLDER_ITEM,
		BaseItemKind.USER_VIEW,
		BaseItemKind.COLLECTION_FOLDER,
	)

	private fun title(id: Int, argument: String? = null) = BrowseRowTitle.Resource(id, argument)

	/** [latestCount]: how many titles "Recently added" shows, here and on the pages of the other libraries. */
	fun movies(folder: BaseItemDto, latestCount: Int = LIMIT_LATEST): List<BrowseRowSpec> = listOf(
		BrowseRowSpec(
			key = "resume",
			title = title(R.string.lbl_continue_watching),
			query = BrowseRowQuery.Items(BrowsingUtils.createResumeItemsRequest(folder.id, BaseItemKind.MOVIE)),
			triggers = setOf(ChangeTriggerType.MoviePlayback),
		),
		BrowseRowSpec(
			key = "latest",
			title = title(R.string.lbl_latest),
			query = BrowseRowQuery.Latest(BrowsingUtils.createLatestMediaRequest(folder.id, count = latestCount)),
			cards = latest,
			triggers = setOf(ChangeTriggerType.MoviePlayback, ChangeTriggerType.LibraryUpdated),
		),
		favorites(folder, BaseItemKind.MOVIE),
		BrowseRowSpec(
			key = "collections",
			title = title(R.string.lbl_collections),
			query = BrowseRowQuery.Items(BrowsingUtils.createCollectionsRequest(folder.id)),
			pageSize = PAGE,
			triggers = setOf(ChangeTriggerType.LibraryUpdated),
		),
		views(BrowseButton.SUGGESTED, BrowseButton.GRID, BrowseButton.BY_LETTER, BrowseButton.GENRES, BrowseButton.RANDOM),
	)

	fun shows(folder: BaseItemDto, latestCount: Int = LIMIT_LATEST): List<BrowseRowSpec> = listOf(
		BrowseRowSpec(
			key = "resume",
			title = title(R.string.lbl_continue_watching),
			query = BrowseRowQuery.Items(BrowsingUtils.createResumeItemsRequest(folder.id, BaseItemKind.EPISODE)),
			triggers = setOf(ChangeTriggerType.TvPlayback),
		),
		BrowseRowSpec(
			key = "nextup",
			title = title(R.string.lbl_next_up),
			query = BrowseRowQuery.NextUp(BrowsingUtils.createGetNextUpRequest(folder.id)),
			cards = nextUp,
			triggers = setOf(ChangeTriggerType.TvPlayback),
		),
		BrowseRowSpec(
			key = "latest",
			title = title(R.string.lbl_latest),
			query = BrowseRowQuery.Latest(BrowsingUtils.createLatestMediaRequest(folder.id, BaseItemKind.EPISODE, true, latestCount)),
			cards = latest,
			triggers = setOf(ChangeTriggerType.LibraryUpdated),
		),
		favorites(folder, BaseItemKind.SERIES),
		views(BrowseButton.GRID, BrowseButton.BY_LETTER, BrowseButton.GENRES, BrowseButton.RANDOM),
	)

	fun music(folder: BaseItemDto, latestCount: Int = LIMIT_LATEST): List<BrowseRowSpec> = listOf(
		BrowseRowSpec(
			key = "latest",
			title = title(R.string.lbl_latest),
			query = BrowseRowQuery.Latest(BrowsingUtils.createLatestMediaRequest(folder.id, BaseItemKind.AUDIO, true, latestCount)),
			cards = latest,
			triggers = setOf(ChangeTriggerType.LibraryUpdated),
		),
		BrowseRowSpec(
			key = "lastplayed",
			title = title(R.string.lbl_last_played),
			query = BrowseRowQuery.Items(BrowsingUtils.createLastPlayedRequest(folder.id)),
			cards = static,
			triggers = setOf(ChangeTriggerType.MusicPlayback, ChangeTriggerType.LibraryUpdated),
		),
		favorites(folder, BaseItemKind.MUSIC_ALBUM).copy(cards = static),
		BrowseRowSpec(
			key = "playlists",
			title = title(R.string.lbl_playlists),
			query = BrowseRowQuery.Items(BrowsingUtils.createPlaylistsRequest()),
			pageSize = PAGE,
			cards = static,
			triggers = setOf(ChangeTriggerType.LibraryUpdated),
			// The favorite songs are a playlist of their own, also without any other
			buttons = listOf(BrowseButton.FAVORITE_SONGS),
			keepWithoutItems = true,
		),
		views(
			BrowseButton.ALBUMS,
			BrowseButton.ALBUM_ARTISTS,
			BrowseButton.ARTISTS,
			BrowseButton.GENRES,
			BrowseButton.RANDOM,
			BrowseButton.SHUFFLE_SONGS,
		),
	)

	private fun favorites(folder: BaseItemDto, type: BaseItemKind) = BrowseRowSpec(
		key = "favorites",
		title = title(R.string.lbl_favorites),
		query = BrowseRowQuery.Items(BrowsingUtils.createFavoriteItemsRequest(folder.id, type)),
		pageSize = PAGE,
		triggers = setOf(ChangeTriggerType.LibraryUpdated, ChangeTriggerType.FavoriteUpdate),
	)

	private fun views(vararg buttons: BrowseButton) = BrowseRowSpec(
		key = "views",
		title = title(R.string.lbl_views),
		query = BrowseRowQuery.Buttons,
		buttons = buttons.toList(),
		keepWithoutItems = true,
	)

	/** The live TV rows that are there anyway. */
	fun liveTv(manage: Boolean): List<BrowseRowSpec> = listOf(
		BrowseRowSpec(
			key = "onnow",
			title = title(R.string.lbl_on_now),
			query = BrowseRowQuery.Programs(BrowsingUtils.createLiveTVOnNowRequest()),
			cards = static,
		),
		BrowseRowSpec(
			key = "comingup",
			title = title(R.string.lbl_coming_up),
			query = BrowseRowQuery.Programs(BrowsingUtils.createLiveTVUpcomingRequest()),
			cards = static,
		),
		BrowseRowSpec(
			key = "favoritechannels",
			title = title(R.string.lbl_favorite_channels),
			query = BrowseRowQuery.Channels(BrowsingUtils.createLiveTVChannelsRequest(true)),
			pageSize = PAGE_CHANNELS,
		),
		BrowseRowSpec(
			key = "otherchannels",
			title = title(R.string.lbl_other_channels),
			query = BrowseRowQuery.Channels(BrowsingUtils.createLiveTVChannelsRequest(false)),
			pageSize = PAGE_CHANNELS,
		),
		recentRecordings(limit = null, pageSize = PAGE_RECORDINGS),
		if (manage) views(BrowseButton.GUIDE, BrowseButton.RECORDINGS, BrowseButton.SCHEDULE, BrowseButton.SERIES)
		else views(BrowseButton.GUIDE, BrowseButton.RECORDINGS),
	)

	/** What the live TV overview has on top: the last day, what is about to be recorded, the rest of the last week. */
	fun liveTvTop(recordings: List<BaseItemDto>, timers: List<TimerInfoDto>, now: LocalDateTime): List<BrowseRowSpec> {
		val dayAgo = now.minusDays(1)
		val weekAgo = now.minusWeeks(1)
		val day = recordings.filter { it.dateCreated?.isAfter(dayAgo) == true }
		val week = recordings.filter { item -> item.dateCreated?.let { !it.isAfter(dayAgo) && it.isAfter(weekAgo) } == true }
		return listOfNotNull(
			fixed("past24hours", title(R.string.past_24_hours), day, BrowseCardStyle(recordings = true)),
			next24Hours(timers, now),
			fixed("pastweek", title(R.string.past_week), week, BrowseCardStyle(recordings = true)),
		)
	}

	/** The recordings that start within a day, null when there are none. */
	fun next24Hours(timers: List<TimerInfoDto>, now: LocalDateTime): BrowseRowSpec? {
		val end = now.plusDays(1)
		// A timer without a start time is none of the next hours
		val near = timers.filter { it.startDate?.isBefore(end) == true }.mapNotNull { it.toProgram() }
		return fixed("next24hours", title(R.string.scheduled_in_next_24_hours), near)
	}

	private fun fixed(key: String, title: BrowseRowTitle, items: List<BaseItemDto>, cards: BrowseCardStyle = BrowseCardStyle()) =
		if (items.isEmpty()) null else BrowseRowSpec(key, title, BrowseRowQuery.Fixed(items), cards = cards)

	private fun recentRecordings(limit: Int?, pageSize: Int) = BrowseRowSpec(
		key = "recentrecordings",
		title = title(R.string.lbl_recent_recordings),
		query = BrowseRowQuery.Recordings(BrowsingUtils.createLiveTVRecordingsRequest(limit)),
		pageSize = pageSize,
		cards = recording,
	)

	fun recordings(): List<BrowseRowSpec> {
		fun kind(key: String, name: Int, query: BrowseRowQuery) = BrowseRowSpec(key, title(name), query, cards = recording)
		return listOf(
			recentRecordings(limit = LIMIT_RECENT_RECORDINGS, pageSize = 0),
			kind("series", R.string.lbl_tv_series, BrowseRowQuery.Recordings(BrowsingUtils.createLiveTVSeriesRecordingsRequest())),
			kind("movies", R.string.lbl_movies, BrowseRowQuery.Recordings(BrowsingUtils.createLiveTVMovieRecordingsRequest())),
			kind("sports", R.string.lbl_sports, BrowseRowQuery.Recordings(BrowsingUtils.createLiveTVSportsRecordingsRequest())),
			kind("kids", R.string.lbl_kids, BrowseRowQuery.Recordings(BrowsingUtils.createLiveTVKidsRecordingsRequest())),
			views(BrowseButton.SCHEDULE, BrowseButton.SERIES_RECORDINGS),
		)
	}

	fun seriesRecordings(manage: Boolean): List<BrowseRowSpec> = listOf(
		BrowseRowSpec(
			key = "seriestimers",
			title = title(R.string.lbl_series_recordings),
			query = BrowseRowQuery.SeriesTimers,
			buttons = if (manage) listOf(BrowseButton.RECORDINGS, BrowseButton.SCHEDULE, BrowseButton.SERIES)
			else listOf(BrowseButton.RECORDINGS),
		)
	)

	/** The planned recordings, a row for each day. */
	fun schedule(timers: List<TimerInfoDto>): List<BrowseRowSpec> = timers
		.filter { it.startDate != null }
		.mapNotNull { it.toProgram() }
		.filter { it.startDate != null }
		.sortedBy { it.startDate }
		.groupBy { requireNotNull(it.startDate).toLocalDate() }
		.map { (day, programs) ->
			BrowseRowSpec(
				key = "day-$day",
				title = BrowseRowTitle.Day(day.atStartOfDay()),
				query = BrowseRowQuery.Fixed(programs),
				cards = info,
			)
		}

	private val videoPlayback = setOf(ChangeTriggerType.MoviePlayback, ChangeTriggerType.TvPlayback)

	fun collection(folder: BaseItemDto): List<BrowseRowSpec> {
		val items = GetItemsRequest(fields = ItemRepository.itemFields, parentId = folder.id)
		fun row(key: String, name: Int, request: GetItemsRequest) =
			BrowseRowSpec(key, title(name), BrowseRowQuery.Items(request), PAGE_FOLDER, triggers = videoPlayback)
		return listOf(
			row("movies", R.string.lbl_movies, items.copy(includeItemTypes = setOf(BaseItemKind.MOVIE))),
			row("series", R.string.lbl_tv_series, items.copy(includeItemTypes = setOf(BaseItemKind.SERIES))),
			row("other", R.string.lbl_other, items.copy(excludeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES))),
		)
	}

	/** [latestWatched]: "Recently added" keeps what was watched. */
	fun folder(folder: BaseItemDto, latestCount: Int = LIMIT_LATEST, latestWatched: Boolean = false): List<BrowseRowSpec> {
		if ((folder.childCount ?: 0) == 0 && folder.type !in uncountedTypes) return emptyList()
		val items = GetItemsRequest(fields = ItemRepository.itemFields, parentId = folder.id)
		return buildList {
			if (folder.type in folderTypes) {
				val newest = items.copy(limit = LIMIT_FOLDER, sortOrder = setOf(SortOrder.DESCENDING))
				if (folder.type != BaseItemKind.CHANNEL_FOLDER_ITEM) add(
					BrowseRowSpec(
						key = "resume",
						title = title(R.string.lbl_continue_watching),
						query = BrowseRowQuery.Items(
							newest.copy(filters = setOf(ItemFilter.IS_RESUMABLE), sortBy = setOf(ItemSortBy.DATE_PLAYED))
						),
						triggers = videoPlayback,
					)
				)
				add(
					BrowseRowSpec(
						key = "latest",
						title = title(R.string.lbl_latest),
						query = BrowseRowQuery.Items(
							newest.copy(
								limit = latestCount,
								filters = if (latestWatched) null else setOf(ItemFilter.IS_UNPLAYED),
								sortBy = setOf(ItemSortBy.DATE_CREATED),
							)
						),
						triggers = videoPlayback,
					)
				)
			}

			val season = folder.type == BaseItemKind.SEASON
			val name = folder.name
			add(
				BrowseRowSpec(
					key = "items",
					title = if (season && name != null) BrowseRowTitle.Text(name) else title(R.string.lbl_by_name),
					query = BrowseRowQuery.Items(items),
					pageSize = PAGE_FOLDER,
					// Several episodes may have played by now, not only the focused one
					triggers = videoPlayback,
				)
			)
			if (!season) return@buildList

			add(
				BrowseRowSpec(
					key = "specials",
					title = title(R.string.lbl_specials),
					query = BrowseRowQuery.Specials(folder.id),
					cards = info.copy(imageType = ImageType.THUMB),
				)
			)
			val seriesId = folder.seriesId ?: folder.parentId ?: return@buildList
			add(
				BrowseRowSpec(
					key = "seasons",
					title = title(R.string.lbl_seasons),
					query = BrowseRowQuery.Items(
						items.copy(
							parentId = seriesId,
							includeItemTypes = setOf(BaseItemKind.SEASON),
							excludeItemIds = setOf(folder.id),
						)
					),
					pageSize = PAGE_FOLDER,
				)
			)
			add(
				BrowseRowSpec(
					key = "series",
					title = title(R.string.lbl_series),
					query = BrowseRowQuery.Items(GetItemsRequest(fields = ItemRepository.itemFields, ids = setOf(seriesId))),
					pageSize = PAGE_FOLDER,
				)
			)
		}
	}

	/** "Because you watched …" for each of the [watched] movies. */
	fun suggestions(watched: List<BaseItemDto>): List<BrowseRowSpec> = watched.map { item ->
		BrowseRowSpec(
			key = "similar-${item.id}",
			title = title(R.string.because_you_watched, item.name.orEmpty()),
			query = BrowseRowQuery.Similar(
				GetSimilarItemsRequest(itemId = item.id, fields = ItemRepository.itemFields, limit = SUGGESTION_ITEMS)
			),
		)
	}

	private fun split(key: String, name: String, request: GetItemsRequest) =
		BrowseRowSpec(key, BrowseRowTitle.Text(name), BrowseRowQuery.Items(request), PAGE_SPLIT, info)

	private fun splitRequest(folder: BaseItemDto, includeType: String?) = GetItemsRequest(
		parentId = folder.id,
		sortBy = setOf(ItemSortBy.SORT_NAME),
		includeItemTypes = includeType?.let(BaseItemKind::fromNameOrNull)?.let(::setOf),
		recursive = true,
		// Only cards, no texts of the items
		fields = ItemRepository.browseFields,
	)

	fun genres(folder: BaseItemDto, includeType: String?, genres: List<BaseItemDto>): List<BrowseRowSpec> {
		val request = splitRequest(folder, includeType)
		return genres.map { genre ->
			val name = genre.name.orEmpty()
			split("genre-${genre.id}", name, request.copy(genres = setOf(name)))
		}
	}

	/** "#" for everything before the first letter, then a row for each of the [letters]. */
	fun letters(folder: BaseItemDto, includeType: String?, letters: String): List<BrowseRowSpec> {
		if ((folder.childCount ?: 0) <= 0) return emptyList()
		val request = splitRequest(folder, includeType)
		val alphabet = alphabetLetters(letters)
		return buildList {
			add(split("letter-#", "#", request.copy(nameLessThan = alphabet.firstOrNull())))
			alphabet.forEach { letter -> add(split("letter-$letter", letter, request.copy(nameStartsWith = letter))) }
		}
	}

	/** The rows of [page]; [manage]: the user may manage recordings, [letters]: the alphabet of the app's language. */
	@Suppress("LongParameterList", "CyclomaticComplexMethod")
	fun source(
		api: ApiClient,
		page: BrowsePage,
		folder: BaseItemDto?,
		includeType: String?,
		manage: Boolean,
		letters: String,
		musicSizes: Map<String, Int> = emptyMap(),
		latestCount: Int = LIMIT_LATEST,
		latestWatched: Boolean = false,
	): BrowseRowsSource = when (page) {
		BrowsePage.OVERVIEW -> when (folder?.collectionType) {
			CollectionType.MOVIES -> BrowseRowsSource(movies(folder, latestCount))
			CollectionType.TVSHOWS -> BrowseRowsSource(shows(folder, latestCount))
			CollectionType.MUSIC -> BrowseRowsSource(music(folder, latestCount).withSizes(musicSizes))
			CollectionType.LIVETV -> liveTv(manage).let { rows ->
				BrowseRowsSource(rows, changing = true) {
					coroutineScope {
						val recordings = async(Dispatchers.IO) {
							api.liveTvApi.getRecordings(
								BrowsingUtils.createLiveTVRecordingsRequest(LIMIT_RECENT_RECORDINGS)
							).content.items
						}
						val timers = async(Dispatchers.IO) { api.liveTvApi.getTimers().content.items }
						liveTvTop(recordings.await(), timers.await(), LocalDateTime.now()) + rows
					}
				}
			}

			else -> BrowseRowsSource(emptyList())
		}

		BrowsePage.COLLECTION -> BrowseRowsSource(folder?.let(::collection).orEmpty())
		BrowsePage.FOLDER -> BrowseRowsSource(folder?.let { folder(it, latestCount, latestWatched) }.orEmpty())
		BrowsePage.LETTERS -> BrowseRowsSource(folder?.let { letters(it, includeType, letters) }.orEmpty())
		BrowsePage.SERIES_RECORDINGS -> BrowseRowsSource(seriesRecordings(manage))

		BrowsePage.SUGGESTIONS -> if (folder == null) BrowseRowsSource(emptyList()) else BrowseRowsSource(null) {
			val watched = withContext(Dispatchers.IO) {
				api.itemsApi.getItems(
					parentId = folder.id,
					includeItemTypes = setOf(BaseItemKind.MOVIE),
					sortOrder = setOf(SortOrder.DESCENDING),
					sortBy = setOf(ItemSortBy.DATE_PLAYED),
					limit = SUGGESTION_ROWS,
					recursive = true,
				).content.items
			}
			suggestions(watched)
		}

		BrowsePage.GENRES -> if ((folder?.childCount ?: 0) <= 0) BrowseRowsSource(emptyList()) else BrowseRowsSource(null) {
			val genres = withContext(Dispatchers.IO) {
				api.genresApi.getGenres(parentId = folder?.id, sortBy = setOf(ItemSortBy.SORT_NAME)).content.items
			}
			genres(requireNotNull(folder), includeType, genres)
		}

		BrowsePage.RECORDINGS -> recordings().let { rows ->
			BrowseRowsSource(rows, changing = true) {
				val timers = withContext(Dispatchers.IO) { api.liveTvApi.getTimers().content.items }
				listOfNotNull(next24Hours(timers, LocalDateTime.now())) + rows
			}
		}

		BrowsePage.SCHEDULE -> BrowseRowsSource(null, changing = true) {
			schedule(withContext(Dispatchers.IO) { api.liveTvApi.getTimers().content.items })
		}
	}
}
