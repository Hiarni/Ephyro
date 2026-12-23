package org.jellyfin.androidtv.ui.tv.details

import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.ChangeTriggerType
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.ui.browsing.BrowsingUtils
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItemSelectAction
import org.jellyfin.androidtv.ui.tv.browse.BrowseCardStyle
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowQuery
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowSpec
import org.jellyfin.androidtv.ui.tv.browse.BrowseRowTitle
import org.jellyfin.androidtv.util.sdk.buildChapterItems
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.PersonKind

/** Which rows the settings allow on a details page. */
data class DetailRowSettings(
	val cast: Boolean = true,
	/** Height of the pictures of people. */
	val castSize: Int = 130,
	val chapters: Boolean = true,
	/** Heights of the cards of the other rows that can be sized. */
	val chapterSize: Int = 120,
	val similarSize: Int = BrowseCardStyle.INFO_HEIGHT,
	val layout: DetailLayout = DetailLayout(),
)

/** The rows below the header of a details page, by what it shows. The technical details follow after them. */
object DetailRows {
	private const val PAGE = 100
	private const val NEXT_EPISODES = 20
	private const val HEIGHT_NEXT_UP = 130
	private const val HEIGHT_SMALL = 120

	private val played = setOf(ChangeTriggerType.MoviePlayback, ChangeTriggerType.TvPlayback)
	private val episodePlayed = setOf(ChangeTriggerType.TvPlayback)

	fun of(item: BaseItemDto, settings: DetailRowSettings): List<BrowseRowSpec> {
		val rows = all(item, settings)
		// Persons and artists consist of their works: nothing to hide or to move
		if (rows.none { DetailRowKind.of(it.key) != null }) return rows
		return settings.layout.ordered(rows.filter { name(it) !in settings.layout.hidden }, ::name)
	}

	private fun name(row: BrowseRowSpec) = DetailRowKind.of(row.key)?.key ?: row.key

	private fun all(item: BaseItemDto, settings: DetailRowSettings): List<BrowseRowSpec> = when (item.type) {
		BaseItemKind.MOVIE -> listOfNotNull(
			additionalParts(item),
			people("cast", R.string.lbl_cast_crew, item, settings),
			specials(item),
			trailers(item),
			chapters(item, settings),
			similar(item, QueryType.SimilarMovies, settings),
		)

		BaseItemKind.TRAILER -> listOfNotNull(
			people("cast", R.string.lbl_cast_crew, item, settings),
			similar(item, QueryType.SimilarMovies, settings),
		)

		BaseItemKind.PERSON -> listOf(
			works("movies", R.string.lbl_movies, item, BaseItemKind.MOVIE),
			works("series", R.string.lbl_tv_series, item, BaseItemKind.SERIES),
			works("episodes", R.string.lbl_episodes, item, BaseItemKind.EPISODE),
		)

		BaseItemKind.MUSIC_ARTIST -> listOf(
			row(
				key = "albums",
				title = R.string.lbl_albums,
				query = BrowseRowQuery.Items(BrowsingUtils.createArtistItemsRequest(item.id, BaseItemKind.MUSIC_ALBUM)),
				pageSize = PAGE,
			),
		)

		BaseItemKind.SERIES -> listOfNotNull(
			row(
				key = "nextup",
				title = R.string.lbl_next_up,
				query = BrowseRowQuery.SeriesNextUp(BrowsingUtils.createSeriesGetNextUpRequest(item.id)),
				cards = style(HEIGHT_NEXT_UP),
				triggers = episodePlayed,
			),
			row(
				key = "seasons",
				title = R.string.lbl_seasons,
				query = BrowseRowQuery.Seasons(BrowsingUtils.createSeasonsRequest(item.id)),
				triggers = episodePlayed,
			),
			specials(item),
			row(
				key = "upcoming",
				title = R.string.lbl_upcoming,
				query = BrowseRowQuery.Upcoming(BrowsingUtils.createUpcomingEpisodesRequest(item.id)),
			),
			people("cast", R.string.lbl_cast_crew, item, settings),
			similar(item, QueryType.SimilarSeries, settings),
		)

		BaseItemKind.EPISODE -> listOfNotNull(
			additionalParts(item),
			nextEpisodes(item),
			people("guests", R.string.lbl_guest_stars, item, settings, PersonKind.GUEST_STAR),
			chapters(item, settings),
		)

		else -> emptyList()
	}

	private fun style(height: Int = BrowseCardStyle.INFO_HEIGHT, static: Boolean = false) =
		BrowseCardStyle(height = height, showInfo = true, staticHeight = static)

	private fun row(
		key: String,
		title: Int,
		query: BrowseRowQuery,
		cards: BrowseCardStyle = style(),
		pageSize: Int = 0,
		triggers: Set<ChangeTriggerType> = played,
	) = BrowseRowSpec(key, BrowseRowTitle.Resource(title), query, pageSize, cards, triggers)

	private fun works(key: String, title: Int, person: BaseItemDto, type: BaseItemKind) = row(
		key = key,
		title = title,
		query = BrowseRowQuery.Items(BrowsingUtils.createPersonItemsRequest(person.id, type)),
		pageSize = PAGE,
	)

	private fun additionalParts(item: BaseItemDto) = if ((item.partCount ?: 0) <= 0) null else
		row("parts", R.string.lbl_additional_parts, BrowseRowQuery.AdditionalParts(item.id))

	private fun specials(item: BaseItemDto) = if ((item.specialFeatureCount ?: 0) <= 0) null else
		row("specials", R.string.lbl_specials, BrowseRowQuery.Specials(item.id))

	/** A single trailer has its button. OK plays them: a trailer has no page of its own worth a stop. */
	private fun trailers(item: BaseItemDto) = if ((item.localTrailerCount ?: 0) <= 1) null else
		row("trailers", R.string.lbl_trailers, BrowseRowQuery.LocalTrailers(item.id), style().copy(selectAction = BaseRowItemSelectAction.Play))

	private fun similar(item: BaseItemDto, type: QueryType, settings: DetailRowSettings) = row(
		key = "similar",
		title = R.string.lbl_more_like_this,
		query = BrowseRowQuery.Similar(BrowsingUtils.createSimilarItemsRequest(item.id), type),
		cards = style(settings.similarSize),
	)

	private fun people(
		key: String,
		title: Int,
		item: BaseItemDto,
		settings: DetailRowSettings,
		kind: PersonKind? = null,
	): BrowseRowSpec? {
		val people = item.people.orEmpty().filter { kind == null || it.type == kind }
		if (!settings.cast || people.isEmpty()) return null
		return row(key, title, BrowseRowQuery.People(people), style(settings.castSize, static = true))
	}

	private fun chapters(item: BaseItemDto, settings: DetailRowSettings): BrowseRowSpec? {
		if (!settings.chapters || item.chapters.isNullOrEmpty()) return null
		return row("chapters", R.string.lbl_chapters, BrowseRowQuery.Chapters(item.buildChapterItems()), style(settings.chapterSize, static = true))
	}

	private fun nextEpisodes(item: BaseItemDto): BrowseRowSpec? {
		val season = item.seasonId ?: return null
		return row(
			key = "next",
			title = R.string.lbl_next_episode,
			query = BrowseRowQuery.Following(BrowsingUtils.createNextEpisodesRequest(season), item.id, NEXT_EPISODES),
			cards = style(HEIGHT_SMALL, static = true),
			triggers = episodePlayed,
		)
	}
}
