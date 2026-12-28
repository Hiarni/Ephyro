package org.jellyfin.androidtv.ui.playback.external

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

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
		private companion object {
			val ONLY_LEFT = 1.minutes

			/** When less than that was left to watch, so much of it is the whole. */
			const val WATCHED = 0.9
		}

		/**
		 * Whether there is something to report after the player was open for [open] with [left] still to watch. Not when it was only
		 * left: told of the end without a position, the server takes the item for watched. VLC answers the same when an item is over and when it was left
		 * before the first picture, other players say nothing at all, so only the time tells.
		 */
		fun tellsAnything(open: Duration, left: Duration?) = position != null || completed == true ||
			(completed == null && open >= minOf(ONLY_LEFT, left?.takeIf { it > Duration.ZERO }?.times(WATCHED) ?: ONLY_LEFT))
	}

	data object Failed : ExternalPlayResult
}
