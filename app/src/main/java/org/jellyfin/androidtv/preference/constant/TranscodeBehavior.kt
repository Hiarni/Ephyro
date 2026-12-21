package org.jellyfin.androidtv.preference.constant

import org.jellyfin.androidtv.R
import org.jellyfin.preference.PreferenceEnum

enum class TranscodeBehavior(
	override val nameRes: Int,
) : PreferenceEnum {
	/** The server decides: direct play when possible, otherwise transcode. */
	AUTO(R.string.transcode_behavior_auto),

	/** Only play the original file; if the device can't, playback fails instead of transcoding. */
	NEVER(R.string.transcode_behavior_never),

	/** Always let the server transcode, e.g. for files that play badly directly. */
	ALWAYS(R.string.transcode_behavior_always),
}
