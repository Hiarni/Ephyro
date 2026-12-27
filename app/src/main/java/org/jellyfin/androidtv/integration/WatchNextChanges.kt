package org.jellyfin.androidtv.integration

import org.jellyfin.sdk.model.api.BaseItemDto
import java.time.Instant
import java.time.ZoneId

/** What the watch next row of the Android TV home screen holds of an item. */
data class WatchNextEntry(
	val programId: Long,
	val itemId: String?,
	/** The system only hides what the user takes out of the row. */
	val removedByUser: Boolean,
	val continues: Boolean,
	val engaged: Instant,
)

data class WatchNextChanges(val delete: List<Long>, val add: List<BaseItemDto>)

/**
 * What to change so the row shows [items]. Entries that don't need to be touched are kept, so they keep their place. One the user
 * took out stays as it is, hidden, until the item was watched again: deleted it would be unknown, and come back with the next run.
 */
fun watchNextChanges(entries: List<WatchNextEntry>, items: List<BaseItemDto>, zone: ZoneId = ZoneId.systemDefault()): WatchNextChanges {
	val itemsById = items.associateBy { it.id.toString() }
	val (delete, keep) = entries.partition { entry ->
		val item = itemsById[entry.itemId] ?: return@partition true
		val lastPlayed = item.userData?.lastPlayedDate?.atZone(zone)?.toInstant()
		if (entry.removedByUser) lastPlayed != null && lastPlayed.toEpochMilli() > entry.engaged.toEpochMilli()
		else entry.continues
	}
	val kept = keep.mapTo(mutableSetOf()) { it.itemId }
	return WatchNextChanges(delete.map { it.programId }, items.filter { it.id.toString() !in kept })
}
