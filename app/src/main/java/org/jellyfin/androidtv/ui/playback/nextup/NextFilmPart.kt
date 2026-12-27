package org.jellyfin.androidtv.ui.playback.nextup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import timber.log.Timber
import java.time.LocalDateTime
import java.util.UUID

/** Films one answer of the server brings. The next part mostly came out within a few years. */
internal const val FILMS_PER_REQUEST = 200

private const val FILM_SERIES = "TmdbCollection"
private const val FILM = "Tmdb"

private fun BaseItemDto.provider(name: String) =
	providerIds?.entries?.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.takeIf { it.isNotBlank() }

/** The films that came out at or after a day, the oldest first, from the given place on. */
internal fun laterFilmsRequest(from: LocalDateTime, startIndex: Int) = GetItemsRequest(
	includeItemTypes = setOf(BaseItemKind.MOVIE),
	recursive = true,
	// A server that groups films into their collections would answer with those
	collapseBoxSetItems = false,
	minPremiereDate = from,
	sortBy = setOf(ItemSortBy.PREMIERE_DATE, ItemSortBy.SORT_NAME),
	sortOrder = setOf(SortOrder.ASCENDING),
	fields = setOf(ItemFields.PROVIDER_IDS),
	enableUserData = false,
	enableImages = false,
	enableTotalRecordCount = false,
	startIndex = startIndex,
	limit = FILMS_PER_REQUEST,
)

/**
 * The part that came out after [film] in the same series of films, null when it is the last one or belongs to none. The
 * series is the one of the metadata (TMDB), so a collection of, say, all Christmas films is none.
 */
internal suspend fun nextFilmPart(film: BaseItemDto, load: suspend (GetItemsRequest) -> List<BaseItemDto>): BaseItemDto? {
	val series = film.provider(FILM_SERIES) ?: return null
	val released = film.premiereDate ?: return null
	var startIndex = 0
	while (true) {
		val films = load(laterFilmsRequest(released, startIndex))
		films.firstOrNull { other ->
			val otherReleased = other.premiereDate
			other.provider(FILM_SERIES) == series &&
				// Later, not only another copy of this film or one from the same day that came before it
				otherReleased != null && otherReleased.isAfter(released) &&
				(film.provider(FILM) == null || other.provider(FILM) != film.provider(FILM)) &&
				other.locationType != LocationType.VIRTUAL && other.isPlaceHolder != true
		}?.let { return it }
		if (films.size < FILMS_PER_REQUEST) return null
		startIndex += films.size
	}
}

/** Looks up the next part of a series of films, see [nextFilmPart]. */
class NextFilmPartFinder(private val api: ApiClient) {
	/** Null also when the server does not answer: then the player closes as it does after any other film. */
	suspend fun after(film: UUID): UUID? = try {
		withContext(Dispatchers.IO) {
			nextFilmPart(api.userLibraryApi.getItem(film).content) { api.itemsApi.getItems(it).content.items }?.id
		}
	} catch (error: ApiClientException) {
		Timber.w(error, "Unable to look for the next part of $film")
		null
	}
}
