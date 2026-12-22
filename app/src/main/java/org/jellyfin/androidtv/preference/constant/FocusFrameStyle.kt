package org.jellyfin.androidtv.preference.constant

import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

/** How the focused card is framed, see [org.jellyfin.androidtv.ui.base.focus.focusFrameBands]. */
enum class FocusFrameStyle(
	override val nameRes: Int,
	val descriptionRes: Int,
) : PreferenceEnum {
	/** A hairline edge with a soft shimmer around the cover (default). */
	MOONGLOW(R.string.pref_focus_frame_moonglow, R.string.pref_focus_frame_moonglow_description),

	/** No edge, a wide halo that fades out in two steps. */
	HALO(R.string.pref_focus_frame_halo, R.string.pref_focus_frame_halo_description),

	/** Light falling from the edge into the cover, only a breath of it outside. */
	INNER_GLOW(R.string.pref_focus_frame_inner_glow, R.string.pref_focus_frame_inner_glow_description),

	/** The thin line of earlier versions. */
	LINE(R.string.pref_focus_frame_line, R.string.pref_focus_frame_line_description),

	/** No frame, only the zoom shows the focus. */
	OFF(R.string.pref_focus_frame_off, R.string.pref_focus_frame_off_description),
}
