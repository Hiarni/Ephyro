package org.jellyfin.androidtv.preference

import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.constant.withWatchlist
import org.jellyfin.androidtv.preference.store.DisplayPreferencesStore
import org.jellyfin.preference.Preference
import org.jellyfin.preference.enumPreference
import org.jellyfin.preference.intPreference
import org.jellyfin.sdk.api.client.ApiClient

private const val OWN_ROW = "ephyro_"

class UserSettingPreferences(
	api: ApiClient,
) : DisplayPreferencesStore(
	displayPreferencesId = "usersettings",
	api = api,
	app = "emby",
) {
	companion object {
		val skipBackLength = intPreference("skipBackLength", 10_000)
		val skipForwardLength = intPreference("skipForwardLength", 30_000)

		val homesection0 = enumPreference("homesection0", HomeSectionType.LIBRARY_TILES_SMALL)
		val homesection1 = enumPreference("homesection1", HomeSectionType.LATEST_MEDIA)
		val homesection2 = enumPreference("homesection2", HomeSectionType.RESUME)
		val homesection3 = enumPreference("homesection3", HomeSectionType.NEXT_UP)
		val homesection4 = enumPreference("homesection4", HomeSectionType.NONE)
		val homesection5 = enumPreference("homesection5", HomeSectionType.NONE)
		val homesection6 = enumPreference("homesection6", HomeSectionType.NONE)
		val homesection7 = enumPreference("homesection7", HomeSectionType.NONE)
		val homesection8 = enumPreference("homesection8", HomeSectionType.NONE)
		val homesection9 = enumPreference("homesection9", HomeSectionType.NONE)
	}

	val homesections = listOf(
		homesection0,
		homesection1,
		homesection2,
		homesection3,
		homesection4,
		homesection5,
		homesection6,
		homesection7,
		homesection8,
		homesection9,
	)

	/**
	 * The server only keeps the rows it knows and puts its own default in place of any other. Ephyro's own rows are "none"
	 * to it, and their name goes into a value of its own, which the server keeps as it is.
	 */
	override fun <T : Enum<T>> getEnum(preference: Preference<T>): T {
		val value = super.getEnum(preference)
		if (value != HomeSectionType.NONE) return value
		val own = getString(OWN_ROW + preference.key, "")
		return preference.type.java.enumConstants?.find { it is HomeSectionType && it.isOwn && it.serializedName == own } ?: value
	}

	override fun <V : Enum<V>> setEnum(preference: Preference<*>, value: Enum<V>) {
		if (value is HomeSectionType) {
			setString(OWN_ROW + preference.key, value.serializedName.takeIf { value.isOwn }.orEmpty())
			super.setEnum(preference, if (value.isOwn) HomeSectionType.NONE else value)
		} else {
			super.setEnum(preference, value)
		}
	}

	/** Another client put a row in the place of an own one: that one is given up for good, or it would be back once the place is empty. */
	override suspend fun update(): Boolean {
		if (!super.update()) return false
		val replaced = homesections.filter { getString(OWN_ROW + it.key, "").isNotEmpty() && super.getEnum(it) != HomeSectionType.NONE }
		replaced.forEach { setString(OWN_ROW + it.key, "") }
		// Not saved now it goes along with the next change
		if (replaced.isNotEmpty()) commit()
		return true
	}

	val activeHomesections
		get() = homesections
			.map(::get)
			.filterNot { it == HomeSectionType.NONE }
			.withWatchlist()
}
