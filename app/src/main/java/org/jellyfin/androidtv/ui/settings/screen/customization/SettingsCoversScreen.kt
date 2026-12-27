package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.badge.CardBadgeSettings
import org.jellyfin.androidtv.ui.base.focus.FocusFrameSettings
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.motion.CARD_ZOOM_DEFAULT
import org.jellyfin.androidtv.ui.base.motion.CARD_ZOOM_RANGE
import org.jellyfin.androidtv.ui.base.motion.MotionSettings
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.PercentSlider
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.settings.composable.SettingsLink
import org.jellyfin.androidtv.ui.settings.composable.SettingsSwitch
import org.koin.compose.koinInject

/** The covers everywhere: their shape, how the selected one stands out and what is drawn on them. */
@Composable
fun SettingsCoversScreen() {
	val userPreferences = koinInject<UserPreferences>()

	SettingsColumn(
		title = stringResource(R.string.pref_covers),
		overline = stringResource(R.string.settings),
	) {
		group(R.string.settings_covers_shape)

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
			SettingsLink(
				title = R.string.pref_cover_spacing,
				route = Routes.CUSTOMIZATION_COVER_SPACING,
				caption = coverSpacingLabel(userPreferences[UserPreferences.coverSpacing]),
			)
		}

		group(R.string.settings_covers_selected)

		item {
			val focusFrame by koinInject<FocusFrameSettings>().choice
			SettingsLink(
				title = R.string.pref_focus_frame,
				route = Routes.CUSTOMIZATION_FOCUS_FRAME,
				caption = focusFrameLabel(focusFrame),
			)
		}

		item {
			val settings = koinInject<MotionSettings>()
			val motion by settings.motion

			PercentSlider(
				value = motion.cardZoom,
				range = CARD_ZOOM_RANGE,
				default = CARD_ZOOM_DEFAULT,
				step = 1,
				offset = 100,
				onChange = settings::setCardZoom,
				headingContent = { Text(stringResource(R.string.pref_card_zoom)) },
				captionContent = { Text(stringResource(R.string.pref_card_zoom_description)) },
				modifier = Modifier.focusKey("card_zoom"),
			)
		}

		group(R.string.settings_covers_content)

		item {
			val badges by koinInject<CardBadgeSettings>().choice
			SettingsLink(
				title = R.string.pref_card_badges,
				route = Routes.CUSTOMIZATION_BADGES,
				caption = cardBadgesLabel(badges),
			)
		}

		item { SettingsSwitch(UserPreferences.hideSpoilers, R.string.pref_hide_spoilers, R.string.pref_hide_spoilers_description) }

		item {
			SettingsSwitch(
				preference = UserPreferences.seriesThumbnailsEnabled,
				title = R.string.lbl_use_series_thumbnails,
				description = R.string.lbl_use_series_thumbnails_description,
			)
		}
	}
}
