package org.jellyfin.androidtv.ui.tv.details

import androidx.annotation.StringRes
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.util.StoredOrder
import org.jellyfin.preference.Preference

/** A row of the details pages the user can move and hide. [keys] are the keys it has in DetailRows. */
enum class DetailRowKind(val key: String, @StringRes val nameRes: Int, val keys: Set<String> = setOf(key)) {
	/** One row for each season, see [SEASON_ROW]. */
	SEASONS("seasons", R.string.lbl_seasons),
	NEXT_EPISODES("next", R.string.lbl_next_episode),
	PARTS("parts", R.string.lbl_additional_parts),
	CAST("cast", R.string.lbl_cast_crew, setOf("cast", "guests")),
	SPECIALS("specials", R.string.lbl_specials),
	UPCOMING("upcoming", R.string.lbl_upcoming),
	TRAILERS("trailers", R.string.lbl_trailers),
	CHAPTERS("chapters", R.string.lbl_chapters),
	SIMILAR("similar", R.string.lbl_more_like_this),
	;

	companion object {
		fun of(rowKey: String): DetailRowKind? = 
			if (rowKey.startsWith(SEASON_ROW)) SEASONS else entries.firstOrNull { rowKey in it.keys }
	}
}

/** An order the user made and what they hid, both by key. Empty: as it always was. */
data class DetailLayout(val order: List<String> = emptyList(), val hidden: Set<String> = emptySet()) {
	fun <T> ordered(items: List<T>, key: (T) -> String): List<T> = StoredOrder.apply(items, order, key)

	fun move(all: List<String>, key: String, by: Int) =
		copy(order = StoredOrder.move(StoredOrder.apply(all, order) { it }, order, key, by))

	fun withHidden(key: String, hide: Boolean) = copy(hidden = if (hide) hidden + key else hidden - key)

	companion object {
		/** The buttons that play stay, also those of a series recording: its page has no others. */
		val fixedButtons = setOf(DetailAction.RESUME, DetailAction.PLAY, DetailAction.SERIES_SETTINGS, DetailAction.CANCEL_SERIES)

		/** The buttons in the list of the settings; "more" always comes last. */
		val buttons: List<DetailAction> = DetailAction.entries - DetailAction.MORE - DetailAction.PLAY_WITH

		fun read(preferences: UserPreferences, order: Preference<String>, hidden: Preference<String>) = DetailLayout(
			order = StoredOrder.parse(preferences[order]),
			hidden = StoredOrder.parse(preferences[hidden]).toSet(),
		)

		fun buttons(preferences: UserPreferences) =
			read(preferences, UserPreferences.detailButtonsOrder, UserPreferences.detailButtonsHidden)

		fun rows(preferences: UserPreferences) =
			read(preferences, UserPreferences.detailRowsOrder, UserPreferences.detailRowsHidden)
	}
}
