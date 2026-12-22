package org.jellyfin.androidtv.ui.itemhandling

import org.jellyfin.androidtv.preference.LibraryPreferences
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.androidtv.ui.navigation.Destination
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.CollectionType
import org.koin.java.KoinJavaComponent

object ItemLauncherHelper {
	suspend fun getUserViewDestination(item: BaseItemDto): Destination.Fragment = when (item.collectionType) {
		CollectionType.MOVIES, CollectionType.TVSHOWS -> {
			val preferencesRepository by KoinJavaComponent.inject<PreferencesRepository>(PreferencesRepository::class.java)
			val preferences = preferencesRepository.loadLibraryPreferences(requireNotNull(item.displayPreferencesId))
			if (preferences[LibraryPreferences.enableSmartScreen]) Destinations.librarySmartScreen(item)
			else Destinations.libraryBrowser(item, null)
		}

		CollectionType.MUSIC, CollectionType.LIVETV -> Destinations.librarySmartScreen(item)
		else -> Destinations.libraryBrowser(item, null)
	}
}
