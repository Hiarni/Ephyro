package org.jellyfin.androidtv.ui.navigation

import androidx.compose.runtime.Composable
import org.jellyfin.androidtv.ui.favorites.FavoritesPage
import org.jellyfin.androidtv.ui.favorites.MarkedList
import org.jellyfin.androidtv.ui.home.HomePage
import org.jellyfin.androidtv.ui.navigation.page.ComposePage
import org.jellyfin.androidtv.ui.playback.OpenVideoPlayers
import org.jellyfin.androidtv.ui.playback.nextup.NextFilmPartScreen
import org.jellyfin.androidtv.ui.playback.nextup.NextUpScreen
import org.jellyfin.androidtv.ui.playback.stillwatching.StillWatchingScreen
import org.jellyfin.androidtv.ui.player.photo.PhotoPlayerPage
import org.jellyfin.androidtv.ui.player.video.VideoPlayerPage
import org.jellyfin.androidtv.ui.search.SearchPage
import org.jellyfin.androidtv.ui.tv.browse.BrowsePage
import org.jellyfin.androidtv.ui.tv.browse.TvBrowsePage
import org.jellyfin.androidtv.ui.tv.details.DetailArguments
import org.jellyfin.androidtv.ui.tv.details.ItemDetailsPage
import org.jellyfin.androidtv.ui.tv.guide.LiveTvGuidePage
import org.jellyfin.androidtv.ui.tv.library.TvLibraryPage
import org.jellyfin.androidtv.ui.tv.music.NowPlayingPage
import org.jellyfin.androidtv.ui.tv.tracks.TrackListArguments
import org.jellyfin.androidtv.ui.tv.tracks.TrackListPage
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import org.jellyfin.sdk.model.api.SortOrder
import org.koin.compose.koinInject
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds

@Suppress("TooManyFunctions")
object Destinations {
	// General
	val home = Destination("home", ::HomePage)
	val favorites = Destination("favorites") { FavoritesPage(it, MarkedList.FAVORITES) }
	val watchlist = Destination("watchlist") { FavoritesPage(it, MarkedList.WATCHLIST) }
	fun search(query: String? = null) = Destination("search") { SearchPage(it, query) }

	// Browsing
	fun libraryBrowser(item: BaseItemDto, includeType: String? = null) =
		Destination("library ${item.id}") { TvLibraryPage(it, item, includeType) }

	fun librarySmartScreen(item: BaseItemDto) = browse(BrowsePage.OVERVIEW, item)
	fun collectionBrowser(item: BaseItemDto) = browse(BrowsePage.COLLECTION, item)
	fun folderBrowser(item: BaseItemDto) = browse(BrowsePage.FOLDER, item)
	fun libraryByGenres(item: BaseItemDto, includeType: String) = browse(BrowsePage.GENRES, item, includeType)
	fun libraryByLetter(item: BaseItemDto, includeType: String) = browse(BrowsePage.LETTERS, item, includeType)
	fun librarySuggestions(item: BaseItemDto) = browse(BrowsePage.SUGGESTIONS, item)

	// Item details
	fun itemDetails(item: UUID) = details(DetailArguments(item))

	fun channelDetails(item: UUID, channel: UUID, programInfo: BaseItemDto) =
		details(DetailArguments(item, channelId = channel, program = programInfo))

	fun seriesTimerDetails(item: UUID, seriesTimer: SeriesTimerInfoDto) =
		details(DetailArguments(item, seriesTimer = seriesTimer))

	fun itemList(item: UUID) = Destination("track list $item") { TrackListPage(it, TrackListArguments(item)) }

	fun musicFavorites(parent: UUID) =
		Destination("favorite songs of $parent") { TrackListPage(it, TrackListArguments(itemId = null, favoritesOf = parent)) }

	// Live TV
	val liveTvGuide = Destination("live TV guide", ::LiveTvGuidePage)
	val liveTvSchedule = browse(BrowsePage.SCHEDULE)
	val liveTvRecordings = browse(BrowsePage.RECORDINGS)
	val liveTvSeriesRecordings = browse(BrowsePage.SERIES_RECORDINGS)

	// Playback
	val nowPlaying = Destination("now playing", ::NowPlayingPage)

	/**
	 * The photo player for [item], its album sorted by [albumSortBy] (name if null) in [albumSortOrder]. The player adds
	 * the name as second field like the grids (PhotoPlayerPage.albumSortFields), so only the first field is passed.
	 */
	fun photoPlayer(
		item: UUID,
		autoPlay: Boolean,
		albumSortBy: ItemSortBy?,
		albumSortOrder: SortOrder?,
	) = Destination("photo $item") {
		PhotoPlayerPage(it, item, albumSortBy ?: ItemSortBy.SORT_NAME, albumSortOrder ?: SortOrder.ASCENDING, autoPlay)
	}

	/** Plays the current item of the video queue from [position] in milliseconds. */
	fun videoPlayer(position: Int?) =
		Destination("video player") { VideoPlayerPage(it, position?.takeIf { it > 0 }?.milliseconds) }

	fun nextUp(item: UUID) = Destination("next up $item") { ComposePage(it) { BetweenVideos { NextUpScreen(item) } } }
	fun nextFilmPart(item: UUID) = Destination("next film part $item") { ComposePage(it) { BetweenVideos { NextFilmPartScreen(item) } } }
	fun stillWatching(item: UUID) = Destination("still watching $item") { ComposePage(it) { BetweenVideos { StillWatchingScreen(item) } } }

	/** Back into the player that asked with [nextUp] or [stillWatching], at the current item of the video queue. */
	fun continueVideo() = videoPlayer(0)

	private fun details(arguments: DetailArguments) =
		Destination("details ${arguments.itemId}") { ItemDetailsPage(it, arguments) }

	private fun browse(page: BrowsePage, folder: BaseItemDto? = null, includeType: String? = null) =
		Destination("overview ${page.name.lowercase()} ${folder?.id ?: ""}".trimEnd()) { TvBrowsePage(it, page, folder, includeType) }
}

@Composable
private fun BetweenVideos(content: @Composable () -> Unit) {
	koinInject<OpenVideoPlayers>().Between()
	content()
}
