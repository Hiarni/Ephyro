package org.jellyfin.androidtv.ui.home

import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.preference.UserPreferences

/**
 * Which home sections show the backdrop of the selected item. All sections show it unless the user turned it off for
 * a section; the general backdrop setting under Personalization still applies on top.
 */
object HomeBackdrop {
	fun isEnabled(userPreferences: UserPreferences, section: HomeSectionType?): Boolean =
		section == null || section.serializedName !in offSections(userPreferences)

	fun setEnabled(userPreferences: UserPreferences, section: HomeSectionType, enabled: Boolean) {
		val off = offSections(userPreferences).toMutableSet()
		if (enabled) off.remove(section.serializedName) else off.add(section.serializedName)
		userPreferences[UserPreferences.homeBackdropOff] = off.sorted().joinToString(",")
	}

	private fun offSections(userPreferences: UserPreferences): Set<String> =
		userPreferences[UserPreferences.homeBackdropOff].split(',').filter { it.isNotBlank() }.toSet()
}
