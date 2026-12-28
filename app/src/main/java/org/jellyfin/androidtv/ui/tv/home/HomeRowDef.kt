package org.jellyfin.androidtv.ui.tv.home

import org.jellyfin.androidtv.constant.ChangeTriggerType
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.ui.home.HomeBackdrop
import org.jellyfin.androidtv.ui.tv.card.CardShape
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.MediaType
import java.util.UUID

/** What a home row asks the server for. Plain values, so equal rows are recognised when the settings change. */
sealed interface HomeRowQuery {
	/** Name of the row in the cache on disk: stable over days and app versions; null for rows never shown from it. */
	val cacheName: String?

	data class Resume(val mediaType: MediaType) : HomeRowQuery {
		override val cacheName get() = "resume-${mediaType.serialName}"
	}

	/** [maxDays] 0: no limit. The date itself is worked out when the row loads, so it is never part of the cache name. */
	data class NextUp(val maxDays: Int) : HomeRowQuery {
		override val cacheName get() = "nextup-$maxDays"
	}

	/** [watched] is a setting of the user on the server and not part of the request, but another answer. */
	data class Latest(val libraryId: UUID, val count: Int = DEFAULT_COUNT, val watched: Boolean = false) : HomeRowQuery {
		override val cacheName get() = "latest-$libraryId"

		companion object {
			const val DEFAULT_COUNT = 50
		}
	}

	/** The films and series the user wants to watch, without those they saw by now. */
	data object Watchlist : HomeRowQuery {
		override val cacheName get() = "watchlist"
	}

	/** The films, series and collections with the heart. */
	data object Favorites : HomeRowQuery {
		override val cacheName get() = "favorites"
	}

	/** The libraries as tiles; they come from UserViewsRepository, which keeps them on disk itself. */
	data object Views : HomeRowQuery {
		override val cacheName get() = null
	}

	data object Recordings : HomeRowQuery {
		// Old recordings and programs would be wrong, not just stale
		override val cacheName get() = null
	}

	data object OnNow : HomeRowQuery {
		override val cacheName get() = null
	}

	/** The Live TV buttons, no request; [manage] adds the ones for users who may manage recordings. */
	data class LiveTvButtons(val manage: Boolean) : HomeRowQuery {
		override val cacheName get() = null
	}
}

/** One row of the home screen as the settings ask for it. */
data class HomeRowDef(
	/** Stable key of the row in the list and for its focus memory. */
	val key: String,
	val section: HomeSectionType,
	val query: HomeRowQuery,
	/** Name of the library of a "Latest in …" row. */
	val libraryName: String? = null,
	val backdropKey: String,
	val cardHeight: Int = CARD_HEIGHT,
	val shape: CardShape = CardShape.AUTO,
	val preferParentThumb: Boolean = false,
	/** The row loads again on the way back when one of these happened since. */
	val triggers: Set<ChangeTriggerType> = emptySet(),
) {
	val queryType: QueryType? = when (query) {
		is HomeRowQuery.Resume -> QueryType.Resume
		is HomeRowQuery.NextUp -> QueryType.NextUp
		is HomeRowQuery.Latest -> QueryType.LatestItems
		HomeRowQuery.Views -> QueryType.Views
		HomeRowQuery.Recordings -> QueryType.LiveTvRecording
		HomeRowQuery.OnNow -> QueryType.LiveTvProgram
		HomeRowQuery.Watchlist, HomeRowQuery.Favorites -> QueryType.Items
		is HomeRowQuery.LiveTvButtons -> null
	}

	companion object {
		const val CARD_HEIGHT = 150
		const val BUTTON_HEIGHT = 140
		const val LARGE_TILE_HEIGHT = 126
		const val SMALL_TILE_HEIGHT = 75
	}
}

/** Everything besides the libraries that decides which rows the home screen has. */
data class HomeRowSettings(
	val sections: List<HomeSectionType>,
	val libraryTiles: Boolean = false,
	val nextUpMaxDays: Int = 0,
	val seriesThumbnails: Boolean = true,
	/** Size and shape of the covers, by the backdrop key of the row. */
	val looks: Map<String, HomeRowLook> = emptyMap(),
	val liveTvAccess: Boolean = false,
	val manageRecordings: Boolean = false,
	/** Libraries the user excluded from "Latest" on the server. */
	val latestExcludes: Collection<UUID> = emptyList(),
	/** How many titles the "Latest" rows show, unless the look of a row says otherwise. */
	val latestCount: Int = HomeRowQuery.Latest.DEFAULT_COUNT,
	/** The "Latest" rows keep what was watched, set on the server. */
	val latestWatched: Boolean = false,
)

object HomeRowDefs {
	// Collections excluded from latest rows based on app support and common sense
	private val latestExcludedTypes = setOf(
		CollectionType.PLAYLISTS,
		CollectionType.LIVETV,
		CollectionType.BOXSETS,
		CollectionType.BOOKS,
	)

	/** Libraries that get a "Latest in …" row: all but the excluded types and those the user excluded on the server. */
	fun latestLibraries(libraries: Collection<BaseItemDto>, excludes: Collection<UUID>): List<BaseItemDto> =
		libraries.filterNot { it.collectionType in latestExcludedTypes || it.id in excludes }

	/** The rows in the order of the sections; [libraries] null while they are not known yet (no "Latest" rows then). */
	fun of(settings: HomeRowSettings, libraries: Collection<BaseItemDto>?): List<HomeRowDef> {
		val rows = settings.sections.flatMap { section -> rows(section, settings, libraries.orEmpty()) }.map { row -> row.withLook(settings.looks[row.backdropKey]) }
		// The same section can be chosen twice on the server
		val keys = HashMap<String, Int>()
		return rows.map { row ->
			val count = keys.merge(row.key, 1, Int::plus) ?: 1
			if (count == 1) row else row.copy(key = "${row.key}#$count")
		}
	}

	private fun HomeRowDef.withLook(look: HomeRowLook?): HomeRowDef =
		if (look == null || query is HomeRowQuery.LiveTvButtons) this
		else copy(cardHeight = look.height(cardHeight), shape = look.shape)

	@Suppress("CyclomaticComplexMethod")
	private fun rows(section: HomeSectionType, settings: HomeRowSettings, libraries: Collection<BaseItemDto>): List<HomeRowDef> {
		fun row(
			query: HomeRowQuery,
			cardHeight: Int = HomeRowDef.CARD_HEIGHT,
			preferParentThumb: Boolean = false,
			vararg triggers: ChangeTriggerType,
		) = HomeRowDef(
			key = if (query is HomeRowQuery.LiveTvButtons) "${section.serializedName}-buttons" else section.serializedName,
			section = section,
			query = query,
			backdropKey = HomeBackdrop.homeKey(section),
			cardHeight = cardHeight,
			preferParentThumb = preferParentThumb,
			triggers = triggers.toSet(),
		)

		return when (section) {
			HomeSectionType.LATEST_MEDIA -> latestLibraries(libraries, settings.latestExcludes).map { library ->
				HomeRowDef(
					key = HomeBackdrop.latestKey(library.id),
					section = section,
					query = HomeRowQuery.Latest(
						libraryId = library.id,
						count = settings.looks[HomeBackdrop.latestKey(library.id)]?.count ?: settings.latestCount,
						watched = settings.latestWatched,
					),
					libraryName = library.name.orEmpty(),
					backdropKey = HomeBackdrop.latestKey(library.id),
					preferParentThumb = settings.seriesThumbnails,
					// Its cards show the watched state and the favorites too
					triggers = setOf(
						ChangeTriggerType.LibraryUpdated,
						ChangeTriggerType.TvPlayback,
						ChangeTriggerType.MoviePlayback,
						// Any other video, e.g. a home video
						ChangeTriggerType.MusicPlayback,
						ChangeTriggerType.FavoriteUpdate,
					),
				)
			}

			// The libraries are in the toolbar at the top, so the tile row only shows when the user turned it on. The names
			// are the other way round on the server: its "small" tiles are the large ones here
			HomeSectionType.LIBRARY_TILES_SMALL ->
				if (settings.libraryTiles) listOf(row(HomeRowQuery.Views, HomeRowDef.LARGE_TILE_HEIGHT)) else emptyList()

			HomeSectionType.LIBRARY_BUTTONS ->
				if (settings.libraryTiles) listOf(row(HomeRowQuery.Views, HomeRowDef.SMALL_TILE_HEIGHT)) else emptyList()

			HomeSectionType.RESUME -> listOf(
				row(
					HomeRowQuery.Resume(MediaType.VIDEO),
					triggers = arrayOf(
						ChangeTriggerType.TvPlayback,
						ChangeTriggerType.MoviePlayback,
						ChangeTriggerType.MusicPlayback,
						ChangeTriggerType.FavoriteUpdate,
					),
				)
			)

			HomeSectionType.RESUME_AUDIO -> listOf(
				row(
					HomeRowQuery.Resume(MediaType.AUDIO),
					triggers = arrayOf(ChangeTriggerType.TvPlayback, ChangeTriggerType.MoviePlayback),
				)
			)

			HomeSectionType.ACTIVE_RECORDINGS -> listOf(row(HomeRowQuery.Recordings))
			HomeSectionType.NEXT_UP -> listOf(
				row(
					HomeRowQuery.NextUp(settings.nextUpMaxDays.coerceAtLeast(0)),
					preferParentThumb = settings.seriesThumbnails,
					triggers = arrayOf(ChangeTriggerType.TvPlayback, ChangeTriggerType.FavoriteUpdate),
				)
			)

			HomeSectionType.LIVE_TV -> if (settings.liveTvAccess) listOf(
				row(HomeRowQuery.LiveTvButtons(settings.manageRecordings), HomeRowDef.BUTTON_HEIGHT),
				row(HomeRowQuery.OnNow),
			) else emptyList()

			HomeSectionType.WATCHLIST -> listOf(
				row(
					HomeRowQuery.Watchlist,
					triggers = arrayOf(ChangeTriggerType.FavoriteUpdate, ChangeTriggerType.TvPlayback, ChangeTriggerType.MoviePlayback),
				)
			)

			HomeSectionType.FAVORITES -> listOf(
				row(
					HomeRowQuery.Favorites,
					triggers = arrayOf(ChangeTriggerType.FavoriteUpdate, ChangeTriggerType.TvPlayback, ChangeTriggerType.MoviePlayback),
				)
			)

			// Books are not (yet) supported
			HomeSectionType.RESUME_BOOK,
			HomeSectionType.NONE -> emptyList()
		}
	}
}
