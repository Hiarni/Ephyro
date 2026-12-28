package org.jellyfin.androidtv.constant

import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

/**
 * All possible homesections, "synced" with jellyfin-web.
 *
 * https://github.com/jellyfin/jellyfin-web/blob/master/src/components/homesections/homesections.js
 *
 * [WATCHLIST] and [FAVORITES] are Ephyro's own; jellyfin-web shows nothing in their place and the server doesn't know them.
 */
enum class HomeSectionType(
	override val serializedName: String,
	override val nameRes: Int,
) : PreferenceEnum {
	LATEST_MEDIA("latestmedia", R.string.home_section_latest_media),
	LIBRARY_TILES_SMALL("smalllibrarytiles", R.string.home_section_library),
	LIBRARY_BUTTONS("librarybuttons", R.string.home_section_library_small),
	RESUME("resume", R.string.home_section_resume),
	RESUME_AUDIO("resumeaudio", R.string.home_section_resume_audio),
	RESUME_BOOK("resumebook", R.string.home_section_resume_book),
	ACTIVE_RECORDINGS("activerecordings", R.string.home_section_active_recordings),
	NEXT_UP("nextup", R.string.home_section_next_up),
	LIVE_TV("livetv", R.string.home_section_livetv),
	WATCHLIST("watchlist", R.string.watchlist),
	FAVORITES("favorites", R.string.lbl_favorites),
	NONE("none", R.string.home_section_none),
	;

	val isOwn get() = this == WATCHLIST || this == FAVORITES
}

/** With the watchlist: unless the user gave it a place, it follows what they are watching. It only shows with something on it. */
fun List<HomeSectionType>.withWatchlist(): List<HomeSectionType> {
	if (HomeSectionType.WATCHLIST in this) return this
	val watching = indexOfLast { it == HomeSectionType.RESUME || it == HomeSectionType.NEXT_UP }
	return toMutableList().apply { add(watching + 1, HomeSectionType.WATCHLIST) }
}
