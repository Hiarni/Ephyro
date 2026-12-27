package org.jellyfin.androidtv.ui.playback.external

import kotlin.time.Duration

sealed interface ExternalPlayResult {
	data class Success(
		/**
		 * The position that playback ended on.
		 */
		val position: Duration? = null,

		/**
		 * Whether the playback completed to the end.
		 */
		val completed: Boolean? = null,
	) : ExternalPlayResult {
		/** Not when the player was only left. Told of the end without a position, the server takes the item for watched. */
		val tellsAnything get() = position != null || completed != false
	}

	data object Failed : ExternalPlayResult
}
