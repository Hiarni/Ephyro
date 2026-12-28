package org.jellyfin.androidtv.ui.playback

import org.jellyfin.sdk.model.api.BaseItemDto
import java.util.Collections
import java.util.UUID

/**
 * The videos known to be a further file of the title before them in the queue: an episode or film in two files is one title for the
 * user. The server does not say so on the part itself, so whoever puts them into a queue tells it here.
 */
class VideoParts {
	private val known: MutableSet<UUID> = Collections.synchronizedSet(mutableSetOf<UUID>())

	fun add(parts: List<BaseItemDto>) {
		known += parts.map { it.id }
	}

	operator fun contains(id: UUID?): Boolean = id != null && id in known

	/** These items in a random order, each title with its parts behind it. */
	fun shuffled(items: List<BaseItemDto>): List<BaseItemDto> = titles(items).shuffled().flatten()

	private fun titles(items: List<BaseItemDto>): List<List<BaseItemDto>> = buildList<MutableList<BaseItemDto>> {
		for (item in items) {
			if (item.id in this@VideoParts && isNotEmpty()) last() += item
			else add(mutableListOf(item))
		}
	}
}
