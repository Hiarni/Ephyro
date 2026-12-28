package org.jellyfin.androidtv.ui.tv.home

import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.home.HomeBackdrop
import org.jellyfin.androidtv.ui.tv.card.CardShape
import java.util.UUID

val HOME_ROW_SIZE_RANGE = 60..150
const val HOME_ROW_SIZE_DEFAULT = 100

/** The numbers of titles to choose from for the "Recently added" rows. */
val LATEST_COUNTS = listOf(5, 10, 20, 30, 50, 100)

/** How the user wants the covers of one home row: their size in percent, their shape and, for "Recently added", how many. */
data class HomeRowLook(
	val size: Int = HOME_ROW_SIZE_DEFAULT,
	val shape: CardShape = CardShape.AUTO,
	/** Null: as many as in all rows. */
	val count: Int? = null,
) {
	fun height(default: Int): Int = default * size / 100
}

/** The looks of all home rows, stored as "row=size/shape,…" or "row=size/shape/count,…"; only rows that differ from the default are kept. */
object HomeRowLooks {
	/** The looks Ephyro ships. */
	val Default: Map<String, HomeRowLook> = parse(UserPreferences.homeRowLooks.defaultValue)

	fun parse(value: String): Map<String, HomeRowLook> = value.split(',').mapNotNull { entry ->
		val key = entry.substringBeforeLast('=', "")
		val parts = entry.substringAfterLast('=').split('/')
		val size = parts.first().toIntOrNull()
		if (key.isEmpty() || size == null) return@mapNotNull null
		val shape = CardShape.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: CardShape.AUTO
		val count = parts.getOrNull(2)?.toIntOrNull()?.coerceIn(LATEST_COUNTS.first(), LATEST_COUNTS.last())
		key to HomeRowLook(size.coerceIn(HOME_ROW_SIZE_RANGE), shape, count)
	}.toMap()

	fun serialize(looks: Map<String, HomeRowLook>): String =
		looks.filterValues { it != HomeRowLook() }.entries.joinToString(",") { (key, look) ->
			listOfNotNull(look.size, look.shape.name, look.count).joinToString("/", prefix = "$key=")
		}

	/** How many titles "Recently added" of the library [libraryId] shows, on the home screen and on the library's own page. */
	fun latestCount(userPreferences: UserPreferences, libraryId: UUID): Int =
		parse(userPreferences[UserPreferences.homeRowLooks])[HomeBackdrop.latestKey(libraryId)]?.count
			?: userPreferences[UserPreferences.latestCount]
}
