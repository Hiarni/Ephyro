package org.jellyfin.androidtv.ui.tv.home

import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.tv.card.CardShape

val HOME_ROW_SIZE_RANGE = 60..150
const val HOME_ROW_SIZE_DEFAULT = 100

/** How the user wants the covers of one home row: their size in percent and their shape. */
data class HomeRowLook(
	val size: Int = HOME_ROW_SIZE_DEFAULT,
	val shape: CardShape = CardShape.AUTO,
) {
	fun height(default: Int): Int = default * size / 100
}

/** The looks of all home rows, stored as "row=size/shape,…"; only rows that differ from the default are kept. */
object HomeRowLooks {
	/** The looks Ephyro ships. */
	val Default: Map<String, HomeRowLook> = parse(UserPreferences.homeRowLooks.defaultValue)

	fun parse(value: String): Map<String, HomeRowLook> = value.split(',').mapNotNull { entry ->
		val key = entry.substringBeforeLast('=', "")
		val parts = entry.substringAfterLast('=').split('/')
		val size = parts.first().toIntOrNull()
		if (key.isEmpty() || size == null) return@mapNotNull null
		val shape = CardShape.entries.firstOrNull { it.name == parts.getOrNull(1) } ?: CardShape.AUTO
		key to HomeRowLook(size.coerceIn(HOME_ROW_SIZE_RANGE), shape)
	}.toMap()

	fun serialize(looks: Map<String, HomeRowLook>): String =
		looks.filterValues { it != HomeRowLook() }.entries.joinToString(",") { (key, look) -> "$key=${look.size}/${look.shape.name}" }
}
