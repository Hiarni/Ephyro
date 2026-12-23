package org.jellyfin.androidtv.ui.settings.screen.library

import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.badge.CardBadgeSettings
import org.jellyfin.androidtv.ui.base.focus.FocusFrameSettings
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.settings.screen.customization.cardBadgesLabel
import org.jellyfin.androidtv.ui.settings.screen.customization.coverSpacingLabel
import org.jellyfin.androidtv.ui.settings.screen.customization.focusFrameLabel
import org.jellyfin.sdk.model.api.CollectionType
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

@Composable
fun SettingsLibrariesScreen() {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	val viewModel = koinViewModel<SettingsLibrariesScreenViewModel>()
	val userViews by viewModel.userViews.collectAsState()

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.settings).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_libraries)) },
			)
		}

		item {
			val navigationRepository = koinInject<NavigationRepository>()
			var coverRoundedCorners by rememberPreference(userPreferences, UserPreferences.coverRoundedCorners)

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_cover_rounded)) },
				trailingContent = { Checkbox(checked = coverRoundedCorners) },
				captionContent = { Text(stringResource(R.string.pref_cover_rounded_description)) },
				onClick = {
					coverRoundedCorners = !coverRoundedCorners
					// Cards are drawn when rows are built, start over from a fresh home screen
					navigationRepository.reset()
				},
				modifier = Modifier.focusKey("cover_rounded_corners")
			)
		}

		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_cover_spacing)) },
				captionContent = { Text(coverSpacingLabel(userPreferences[UserPreferences.coverSpacing])) },
				onClick = { router.push(Routes.CUSTOMIZATION_COVER_SPACING) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_COVER_SPACING)
			)
		}

		item {
			val focusFrame by koinInject<FocusFrameSettings>().choice

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_focus_frame)) },
				captionContent = { Text(focusFrameLabel(focusFrame)) },
				onClick = { router.push(Routes.CUSTOMIZATION_FOCUS_FRAME) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_FOCUS_FRAME)
			)
		}

		item {
			val badges by koinInject<CardBadgeSettings>().choice

			ListButton(
				headingContent = { Text(stringResource(R.string.pref_card_badges)) },
				captionContent = { Text(cardBadgesLabel(badges)) },
				onClick = { router.push(Routes.CUSTOMIZATION_BADGES) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_BADGES)
			)
		}

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_per_library)) }) }

		items(userViews) { userView ->
			val allowGridView = viewModel.allowGridView(userView.collectionType)
			val displayPreferencesId = userView.displayPreferencesId

			if (userView.collectionType == CollectionType.LIVETV) {
				ListButton(
					leadingContent = { Icon(painterResource(R.drawable.ic_guide), contentDescription = null) },
					headingContent = { Text(userView.name.orEmpty()) },
					onClick = { router.push(Routes.LIVETV_GUIDE_OPTIONS) },
					modifier = Modifier.focusKey(Routes.LIVETV_GUIDE_OPTIONS)
				)
			} else if (userView.collectionType == CollectionType.MUSIC) {
				ListButton(
					leadingContent = { Icon(painterResource(R.drawable.ic_folder), contentDescription = null) },
					headingContent = { Text(userView.name.orEmpty()) },
					onClick = { router.push(Routes.LIBRARIES_MUSIC, mapOf("itemId" to userView.id.toString())) },
					modifier = Modifier.focusKey("library_${userView.id}")
				)
			} else {
				val canOpen = allowGridView && displayPreferencesId != null

				ListButton(
					leadingContent = { Icon(painterResource(R.drawable.ic_folder), contentDescription = null) },
					headingContent = { Text(userView.name.orEmpty()) },
					enabled = canOpen,
					onClick = {
						if (canOpen) {
							router.push(
								Routes.LIBRARIES_DISPLAY,
								mapOf("itemId" to userView.id.toString(), "displayPreferencesId" to userView.displayPreferencesId!!)
							)
						}
					},
					modifier = Modifier.focusKey("library_${userView.id}")
				)
			}
		}
	}
}
