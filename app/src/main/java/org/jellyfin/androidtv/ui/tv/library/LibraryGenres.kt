package org.jellyfin.androidtv.ui.tv.library

import androidx.annotation.StringRes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.genresApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ItemSortBy
import timber.log.Timber
import java.util.UUID

/** Genres used inside the library [parentId], sorted by name; empty when the server can't tell. Loads on the IO dispatcher. */
suspend fun loadLibraryGenres(api: ApiClient, parentId: UUID): List<String> = genreNames {
	withContext(Dispatchers.IO) {
		api.genresApi.getGenres(parentId = parentId, sortBy = setOf(ItemSortBy.SORT_NAME)).content.items
	}
}

/** The names of the genres [fetch] returns; a server error gives none, as an empty library would. */
internal suspend fun genreNames(fetch: suspend () -> List<BaseItemDto>): List<String> = try {
	fetch().mapNotNull { it.name }
} catch (e: ApiClientException) {
	Timber.w(e, "Failed to load genres")
	emptyList()
}

/** What the genre chip offers once the genres are loaded: the menu, or a note instead of an empty one. */
sealed interface LibraryGenreOffer {
	/** The library has no genres or the server could not be reached: show [message] as a short toast, no menu. */
	data object None : LibraryGenreOffer {
		@StringRes
		val message: Int = R.string.genre_filter_none
	}

	/** The menu with "All genres" first ([genreMenuEntries]); [genreFor] gives the genre a pick stands for. */
	data class Menu(val genres: List<String>, val entries: List<LibraryChoice>) : LibraryGenreOffer {
		fun genreFor(index: Int): String? = genreAt(genres, index)
	}
}

/** The offer for the loaded [genres] while [active] is set; [allLabel] names the entry without a genre. */
fun libraryGenreOffer(genres: List<String>, active: String?, allLabel: String): LibraryGenreOffer =
	if (genres.isEmpty()) LibraryGenreOffer.None
	else LibraryGenreOffer.Menu(genres, genreMenuEntries(genres, active, allLabel))
