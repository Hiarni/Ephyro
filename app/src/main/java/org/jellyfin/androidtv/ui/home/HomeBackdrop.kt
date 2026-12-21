package org.jellyfin.androidtv.ui.home

import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.preference.Preference
import java.util.UUID

/**
 * Where the backdrop of the selected item shows: each home row and each library can turn it off on its own. Everything
 * shows it unless the user turned it off; the general backdrop setting under Personalization still applies on top.
 *
 * Home rows are keyed by their section, the "Latest in …" rows by section and library ("latestmedia:<id>").
 */
object HomeBackdrop {
	private const val LATEST = "latestmedia"

	fun homeKey(section: HomeSectionType): String = section.serializedName
	fun latestKey(libraryId: UUID): String = "$LATEST:$libraryId"

	@JvmStatic
	fun isHomeRowEnabled(userPreferences: UserPreferences, key: String?): Boolean {
		if (key == null) return true
		val off = off(userPreferences, UserPreferences.homeBackdropOff)
		// Before 0.6 the whole "Latest" section was one switch
		return key !in off && !(key.startsWith("$LATEST:") && LATEST in off)
	}

	fun setHomeRowEnabled(userPreferences: UserPreferences, key: String, enabled: Boolean, allLatestKeys: List<String>) {
		val off = off(userPreferences, UserPreferences.homeBackdropOff).toMutableSet()
		// Spell out the old switch for the whole section so single rows can differ
		if (off.remove(LATEST)) off.addAll(allLatestKeys)
		if (enabled) off.remove(key) else off.add(key)
		userPreferences[UserPreferences.homeBackdropOff] = off.sorted().joinToString(",")
	}

	@JvmStatic
	fun isLibraryEnabled(userPreferences: UserPreferences, libraryId: UUID?): Boolean =
		libraryId == null || libraryId.toString() !in off(userPreferences, UserPreferences.libraryBackdropOff)

	fun setLibraryEnabled(userPreferences: UserPreferences, libraryId: UUID, enabled: Boolean) {
		val off = off(userPreferences, UserPreferences.libraryBackdropOff).toMutableSet()
		if (enabled) off.remove(libraryId.toString()) else off.add(libraryId.toString())
		userPreferences[UserPreferences.libraryBackdropOff] = off.sorted().joinToString(",")
	}

	private fun off(userPreferences: UserPreferences, preference: Preference<String>): Set<String> =
		userPreferences[preference].split(',').filter { it.isNotBlank() }.toSet()
}
