package org.jellyfin.androidtv.preference.constant

import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

/** How the controls of the video player are laid out. */
enum class PlayerControlsStyle(override val nameRes: Int, val descriptionRes: Int) : PreferenceEnum {
	/** The calm bar of [CINEMA] while playing, a page about the video while paused (default). */
	INFO(R.string.pref_player_style_info, R.string.pref_player_style_info_description),

	/** One bar for everything: transport in the middle, subtitles and audio at the end, the rest behind "more". */
	CINEMA(R.string.pref_player_style_cinema, R.string.pref_player_style_cinema_description),

	/** Few buttons, all settings with their values in a drawer at the side. */
	DRAWER(R.string.pref_player_style_drawer, R.string.pref_player_style_drawer_description),
}

/** What a paused video shows. */
enum class PlayerPauseView(override val nameRes: Int) : PreferenceEnum {
	/** What belongs to the style. */
	STYLE(R.string.pref_player_pause_style),
	SLIM(R.string.pref_player_pause_slim),
	BAR(R.string.pref_player_pause_bar),
	INFO(R.string.pref_player_pause_info),
	NONE(R.string.pref_player_pause_none),
}

/** When the controls hide after the last key. */
enum class PlayerHideAfter(override val nameRes: Int, val seconds: Int) : PreferenceEnum {
	SHORT(R.string.pref_player_hide_3, 3),
	MEDIUM(R.string.pref_player_hide_5, 5),
	LONG(R.string.pref_player_hide_8, 8),
}

/** How dark the picture gets behind the controls. */
enum class PlayerDim(override val nameRes: Int, val alpha: Float) : PreferenceEnum {
	LIGHT(R.string.pref_player_dim_light, 0.55f),
	MEDIUM(R.string.pref_player_dim_medium, 0.78f),
	STRONG(R.string.pref_player_dim_strong, 0.94f),
}

/** The time at the end of the seek bar. */
enum class PlayerEndTime(override val nameRes: Int) : PreferenceEnum {
	REMAINING(R.string.pref_player_time_remaining),
	TOTAL(R.string.pref_player_time_total),
	ENDS_AT(R.string.pref_player_time_ends_at),
}

/** Chapters on the seek bar. */
enum class PlayerChapterMarks(override val nameRes: Int) : PreferenceEnum {
	NOTCHES(R.string.pref_player_chapters_notches),

	/** Also the picture and name of the chapter while seeking. */
	NOTCHES_PREVIEW(R.string.pref_player_chapters_preview),
	OFF(R.string.pref_player_chapters_off),
}
