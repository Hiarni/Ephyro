package org.jellyfin.androidtv.ui.tv.browse

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.ChangeTriggerType
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.constant.LiveTvOption
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.data.model.ChapterItemInfo
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItemSelectAction
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemPerson
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import org.jellyfin.sdk.model.api.request.GetEpisodesRequest
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.jellyfin.sdk.model.api.request.GetLatestMediaRequest
import org.jellyfin.sdk.model.api.request.GetLiveTvChannelsRequest
import org.jellyfin.sdk.model.api.request.GetNextUpRequest
import org.jellyfin.sdk.model.api.request.GetRecommendedProgramsRequest
import org.jellyfin.sdk.model.api.request.GetRecordingsRequest
import org.jellyfin.sdk.model.api.request.GetSeasonsRequest
import org.jellyfin.sdk.model.api.request.GetSimilarItemsRequest
import org.jellyfin.sdk.model.api.request.GetUpcomingEpisodesRequest
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import java.time.LocalDateTime
import java.util.UUID

/** What the rows of an overview ask the server for. Plain values, so an unchanged row is recognised and kept. */
sealed interface BrowseRowQuery {
	/** The query as the item launcher knows it. */
	val queryType: QueryType?

	/** The contents of a row that asks for nothing, null for all others. */
	val known: List<BrowseContent>? get() = null

	data class Items(val request: GetItemsRequest) : BrowseRowQuery {
		override val queryType get() = QueryType.Items
	}

	data class NextUp(val request: GetNextUpRequest) : BrowseRowQuery {
		override val queryType get() = QueryType.NextUp
	}

	data class Latest(val request: GetLatestMediaRequest) : BrowseRowQuery {
		override val queryType get() = QueryType.LatestItems
	}

	data class Similar(
		val request: GetSimilarItemsRequest,
		override val queryType: QueryType = QueryType.SimilarMovies,
	) : BrowseRowQuery

	data class AdditionalParts(val itemId: UUID) : BrowseRowQuery {
		override val queryType get() = QueryType.AdditionalParts
	}

	data class LocalTrailers(val itemId: UUID) : BrowseRowQuery {
		override val queryType get() = QueryType.Trailers
	}

	data class Seasons(val request: GetSeasonsRequest) : BrowseRowQuery {
		override val queryType get() = QueryType.Season
	}

	data class Upcoming(val request: GetUpcomingEpisodesRequest) : BrowseRowQuery {
		override val queryType get() = QueryType.Upcoming
	}

	/** The next episode of a series and what follows it in its season. */
	data class SeriesNextUp(val request: GetNextUpRequest) : BrowseRowQuery {
		override val queryType get() = QueryType.NextUp
	}

	/** The episodes of [request] without the one it starts with. */
	data class Following(val request: GetEpisodesRequest) : BrowseRowQuery {
		override val queryType get() = QueryType.Items
	}

	/** The cast of an item, which came with it. */
	data class People(val people: List<BaseItemPerson>) : BrowseRowQuery {
		override val queryType get() = QueryType.StaticPeople
		override val known get() = people.map { BrowseContent.Person(it) }
	}

	/** The chapters of an item, which came with it. */
	data class Chapters(val chapters: List<ChapterItemInfo>) : BrowseRowQuery {
		override val queryType get() = QueryType.StaticChapters
		override val known get() = chapters.map { BrowseContent.Chapter(it) }
	}

	data class Specials(val itemId: UUID) : BrowseRowQuery {
		override val queryType get() = QueryType.Specials
	}

	data class Channels(val request: GetLiveTvChannelsRequest) : BrowseRowQuery {
		override val queryType get() = QueryType.LiveTvChannel
	}

	data class Programs(val request: GetRecommendedProgramsRequest) : BrowseRowQuery {
		override val queryType get() = QueryType.LiveTvProgram

		/** [program] does not belong to this row anymore: it is over, or among the upcoming ones it began. */
		fun isPast(program: BaseItemDto, time: LocalDateTime): Boolean =
			(if (request.isAiring == true) program.endDate else program.startDate)?.isAfter(time) == false
	}

	data class Recordings(val request: GetRecordingsRequest) : BrowseRowQuery {
		override val queryType get() = QueryType.LiveTvRecording
	}

	data object SeriesTimers : BrowseRowQuery {
		override val queryType get() = QueryType.SeriesTimer
	}

	/** Items that were already loaded to find out which rows there are. */
	data class Fixed(val items: List<BaseItemDto>) : BrowseRowQuery {
		override val queryType get() = QueryType.StaticItems
		override val known get() = items.map { BrowseContent.Item(it) }
	}

	/** Nothing but the buttons of the row. */
	data object Buttons : BrowseRowQuery {
		override val queryType get() = null
		override val known get() = emptyList<BrowseContent>()
	}
}

/** What a card of an overview stands for. */
sealed interface BrowseContent {
	/** Key of the card in its row. */
	val id: String

	/** The id under which the item is deleted or cancelled on its details page. */
	val itemId: UUID?

	data class Item(val item: BaseItemDto) : BrowseContent {
		override val id get() = item.id.toString()
		override val itemId get() = item.id
	}

	data class Timer(val timer: SeriesTimerInfoDto) : BrowseContent {
		override val id get() = "timer-${timer.id}"
		override val itemId get() = timer.id?.toUUIDOrNull()
	}

	data class Person(val person: BaseItemPerson) : BrowseContent {
		override val id get() = "person-${person.id}"
		override val itemId get() = person.id
	}

	data class Chapter(val chapter: ChapterItemInfo) : BrowseContent {
		override val id get() = "chapter-${chapter.startPositionTicks}"

		// The film itself is not deleted from its own page
		override val itemId get() = null
	}

	data class Button(val button: BrowseButton) : BrowseContent {
		override val id get() = "button-${button.name}"
		override val itemId get() = null
	}
}

/** The buttons of the overviews. The Live TV ones have the ids the item launcher opens by itself. */
enum class BrowseButton(val id: Int, @StringRes val text: Int, @DrawableRes val image: Int? = null) {
	BY_LETTER(0, R.string.lbl_by_letter),
	GENRES(1, R.string.lbl_genres),
	RANDOM(2, R.string.random),
	SUGGESTED(4, R.string.lbl_suggested),
	GRID(6, R.string.lbl_all_items),
	ALBUMS(7, R.string.lbl_albums),
	ARTISTS(8, R.string.lbl_artists),
	FAVORITE_SONGS(9, R.string.lbl_favorites, R.drawable.favorites),
	ALBUM_ARTISTS(12, R.string.lbl_album_artists),
	SHUFFLE_SONGS(13, R.string.lbl_shuffle_all),
	GUIDE(LiveTvOption.LIVE_TV_GUIDE_OPTION_ID, R.string.lbl_live_tv_guide),
	RECORDINGS(LiveTvOption.LIVE_TV_RECORDINGS_OPTION_ID, R.string.lbl_recorded_tv),
	SCHEDULE(LiveTvOption.LIVE_TV_SCHEDULE_OPTION_ID, R.string.lbl_schedule),
	SERIES(LiveTvOption.LIVE_TV_SERIES_OPTION_ID, R.string.lbl_series),
	SERIES_RECORDINGS(LiveTvOption.LIVE_TV_SERIES_OPTION_ID, R.string.lbl_series_recordings),
	;

	companion object {
		/** The button with [id]; the two that open the series recordings do the same. */
		fun of(id: Int): BrowseButton? = entries.firstOrNull { it.id == id }
	}
}

sealed interface BrowseRowTitle {
	data class Resource(@StringRes val id: Int, val argument: String? = null) : BrowseRowTitle
	data class Text(val text: String) : BrowseRowTitle

	/** "Today", "Tomorrow", the weekday or "In x days". */
	data class Day(val date: LocalDateTime) : BrowseRowTitle
}

/** How the cards of a row look: size, image and texts as in the leanback rows. */
data class BrowseCardStyle(
	/** Height of cards in rows of one height ([staticHeight]); others have the size their shape asks for. */
	val height: Int = OVERVIEW_HEIGHT,
	/** Title and subtitle below the focused card. */
	val showInfo: Boolean = false,
	val imageType: ImageType = ImageType.POSTER,
	val staticHeight: Boolean = false,
	val preferParentThumb: Boolean = false,
	/** Episodes and seasons stand for their series (recently added). */
	val showSeries: Boolean = false,
	/** Recordings, which the server sends as movies, episodes and videos. */
	val recordings: Boolean = false,
	/** What OK does on an item that is not opened anyway. */
	val selectAction: BaseRowItemSelectAction = BaseRowItemSelectAction.ShowDetails,
) {
	companion object {
		const val OVERVIEW_HEIGHT = 140
		const val INFO_HEIGHT = 150
	}
}

/** One row of an overview. */
data class BrowseRowSpec(
	/** Stable key of the row on its screen, also for its focus memory. */
	val key: String,
	val title: BrowseRowTitle,
	val query: BrowseRowQuery,
	/** Items per request, more follow as the focus nears the end; 0: one request with its own limit. */
	val pageSize: Int = 0,
	val cards: BrowseCardStyle = BrowseCardStyle(),
	/** The row loads again on the way back when one of these happened since. */
	val triggers: Set<ChangeTriggerType> = emptySet(),
	/** In front of the items. */
	val buttons: List<BrowseButton> = emptyList(),
	/** The buttons also show without a single item. */
	val keepWithoutItems: Boolean = false,
)
