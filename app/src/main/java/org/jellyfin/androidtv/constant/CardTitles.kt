package org.jellyfin.androidtv.constant

import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

/** Where the cards of a library show their title. */
enum class CardTitles(
	override val nameRes: Int,
) : PreferenceEnum {
	/** On the selected card of what its picture does not name: folders, photos, playlists. */
	AUTO(R.string.pref_card_titles_auto),

	/** On the selected card. */
	SELECTED(R.string.pref_card_titles_selected),

	/** Below every card. */
	ALWAYS(R.string.pref_card_titles_always),
	NEVER(R.string.pref_card_titles_never),
}
