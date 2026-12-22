package org.jellyfin.androidtv.ui.livetv

/**
 * The channel watched [last] and the one before it ([previous]), which "previous channel" goes back to. Both are ids, empty when
 * there is none yet.
 */
data class LiveTvChannelHistory(
	val last: String,
	val previous: String,
) {
	/**
	 * The history once [channel] is watched. Watching the same channel again (a retry after an error, a changed audio track, opening it
	 * twice from the guide) keeps the previous one: it used to become the channel itself, and "previous channel" did nothing.
	 */
	fun watch(channel: String): LiveTvChannelHistory = when (channel) {
		last -> this
		else -> LiveTvChannelHistory(last = channel, previous = last)
	}
}
