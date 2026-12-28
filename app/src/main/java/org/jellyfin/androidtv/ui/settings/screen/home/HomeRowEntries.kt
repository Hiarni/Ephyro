package org.jellyfin.androidtv.ui.settings.screen.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.ui.home.HomeBackdrop
import org.jellyfin.androidtv.ui.tv.home.HomeRowDefs
import org.jellyfin.sdk.model.api.CollectionType
import org.koin.compose.koinInject

/** A row of the home screen in the settings, by the key its own settings are stored with. */
data class HomeRowEntry(
	val key: String,
	val title: String,
	/** "Latest in …" a library */
	val latest: Boolean = false,
	/** It shows films, series or episodes, whose covers can be portrait or landscape. */
	val shaped: Boolean = false,
)

/** The rows of the home screen as they are set, "Latest in …" with one for each library. */
@Composable
fun rememberHomeRowEntries(): List<HomeRowEntry> {
	val userSettingPreferences = koinInject<UserSettingPreferences>()
	val userRepository = koinInject<UserRepository>()
	val userViewsRepository = koinInject<UserViewsRepository>()
	val views by remember { userViewsRepository.views }.collectAsState(remember { userViewsRepository.knownViews })
	val latest = remember(views) {
		HomeRowDefs.latestLibraries(views, userRepository.currentUser.value?.configuration?.latestItemsExcludes.orEmpty())
	}
	return userSettingPreferences.activeHomesections.distinct().filterNot { it in withoutRow }.flatMap { section ->
		if (section == HomeSectionType.LATEST_MEDIA) latest.map { library ->
			HomeRowEntry(
				key = HomeBackdrop.latestKey(library.id),
				title = stringResource(R.string.lbl_latest_in, library.name.orEmpty()),
				latest = true,
				shaped = library.collectionType !in unshapedLibraries,
			)
		} else listOf(
			HomeRowEntry(
				key = HomeBackdrop.homeKey(section),
				title = stringResource(section.nameRes),
				shaped = section in shapedSections,
			)
		)
	}
}

// Books are not supported, their section shows nothing
private val withoutRow = setOf(HomeSectionType.NONE, HomeSectionType.RESUME_BOOK)
private val shapedSections =
	setOf(HomeSectionType.RESUME, HomeSectionType.NEXT_UP, HomeSectionType.WATCHLIST, HomeSectionType.FAVORITES)
private val unshapedLibraries = setOf(CollectionType.MUSIC, CollectionType.PHOTOS, CollectionType.HOMEVIDEOS, CollectionType.MUSICVIDEOS)
