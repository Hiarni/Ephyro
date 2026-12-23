package org.jellyfin.androidtv.ui.tv.browse

import androidx.annotation.StringRes
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.tv.home.HomeRowLook
import org.jellyfin.androidtv.ui.tv.home.HomeRowLooks
import java.util.UUID

/** The rows of covers on the start page of a music library, each with a size of its own. */
enum class MusicRow(val key: String, @StringRes val title: Int) {
	LATEST("latest", R.string.lbl_latest),
	LAST_PLAYED("lastplayed", R.string.lbl_last_played),
	FAVORITES("favorites", R.string.lbl_favorites),
	PLAYLISTS("playlists", R.string.lbl_playlists),
	;

	/** The key its size is stored with, for the library [libraryId]. */
	fun lookKey(libraryId: UUID) = "$libraryId:$key"

	companion object {
		/** The sizes in percent that were changed in [libraryId], by the key of the row. */
		fun sizes(userPreferences: UserPreferences, libraryId: UUID): Map<String, Int> =
			sizes(HomeRowLooks.parse(userPreferences[UserPreferences.musicRowLooks]), libraryId)

		fun sizes(looks: Map<String, HomeRowLook>, libraryId: UUID): Map<String, Int> =
			entries.mapNotNull { row -> looks[row.lookKey(libraryId)]?.let { row.key to it.size } }.toMap()
	}
}

/** The rows with their covers scaled by [sizes], in percent. */
fun List<BrowseRowSpec>.withSizes(sizes: Map<String, Int>): List<BrowseRowSpec> = map { row ->
	val size = sizes[row.key] ?: return@map row
	row.copy(cards = row.cards.copy(height = HomeRowLook(size).height(row.cards.height)))
}
