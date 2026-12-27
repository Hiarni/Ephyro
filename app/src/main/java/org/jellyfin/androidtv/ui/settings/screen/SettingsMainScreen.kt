package org.jellyfin.androidtv.ui.settings.screen

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.Ephyro
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.constant.getQualityProfiles
import org.jellyfin.androidtv.data.repository.ExternalAppRepository
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.ui.base.focus.FocusFrameSettings
import org.jellyfin.androidtv.ui.base.motion.MotionSettings
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.settings.composable.SettingsLink
import org.jellyfin.androidtv.ui.settings.composable.SettingsListScope
import org.jellyfin.androidtv.ui.settings.screen.about.UpdateListButton
import org.jellyfin.androidtv.ui.settings.screen.navigation.startViewLabel
import org.jellyfin.androidtv.ui.settings.screen.screensaver.getScreensaverTimeoutOptions
import org.koin.compose.koinInject
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds

private const val SEPARATOR = " · "

/**
 * The first page of the settings: updates on top, then how everything looks, what is on the pages, playback, and the
 * account with the app itself. Each entry says what is chosen behind it.
 */
@Composable
fun SettingsMainScreen() {
	SettingsColumn(
		title = stringResource(R.string.settings),
		overline = stringResource(R.string.app_name),
	) {
		item { UpdateListButton() }

		group(R.string.settings_group_look)
		entry(R.drawable.ic_adjust, R.string.pref_interface, Routes.CUSTOMIZATION) { designSummary() }
		entry(R.drawable.ic_album, R.string.pref_covers, Routes.COVERS) { coversSummary() }
		entry(R.drawable.ic_photos, R.string.pref_backdrops, Routes.CUSTOMIZATION_BACKDROPS) {
			stringResource(koinInject<UserPreferences>()[UserPreferences.backdropBehavior].nameRes)
		}
		entry(R.drawable.ic_moon, R.string.pref_screensaver, Routes.CUSTOMIZATION_SCREENSAVER) { screensaverSummary() }

		group(R.string.settings_group_pages)
		entry(R.drawable.ic_control_select, R.string.pref_navigation, Routes.NAVIGATION) {
			"${stringResource(R.string.pref_start_view)}: ${startViewLabel(koinInject<UserPreferences>()[UserPreferences.startView])}"
		}
		entry(R.drawable.ic_house, R.string.home_prefs, Routes.HOME) { homeSummary() }
		entry(R.drawable.ic_grid, R.string.pref_libraries, Routes.LIBRARIES) { librariesSummary() }
		entry(R.drawable.ic_movie, R.string.pref_details_page, Routes.CUSTOMIZATION_DETAILS) {
			stringResource(R.string.pref_details_page_caption)
		}

		group(R.string.pref_playback)
		entry(R.drawable.ic_tv_play, R.string.pref_player_and_controls, Routes.PLAYBACK) { playerSummary() }
		entry(R.drawable.ic_select_quality, R.string.pref_picture_and_sound, Routes.PLAYBACK_ADVANCED) { pictureSummary() }
		entry(R.drawable.ic_subtitles, R.string.pref_subtitles, Routes.CUSTOMIZATION_SUBTITLES) {
			val size = koinInject<UserPreferences>()[UserPreferences.subtitlesTextSize]
			"${stringResource(R.string.pref_subtitles_size)}: ${size.roundToInt()}"
		}
		entry(R.drawable.ic_photo, R.string.photo_player, Routes.PLAYBACK_PHOTO_PLAYER) {
			val delay = koinInject<UserPreferences>()[UserPreferences.photoPlayerPresentationDelay].milliseconds
			"${stringResource(R.string.photo_display_duration)}: ${delay.inWholeSeconds} s"
		}

		group(R.string.settings_group_app)
		entry(R.drawable.ic_users, R.string.pref_servers_accounts, Routes.AUTHENTICATION) { accountSummary() }
		entry(R.drawable.ic_upload, R.string.pref_backup, Routes.BACKUP) { stringResource(R.string.pref_backup_caption) }
		entry(R.drawable.ic_ephyro, R.string.pref_about_title, Routes.ABOUT) { "${Ephyro.NAME} ${BuildConfig.VERSION_NAME}" }
	}
}

private fun SettingsListScope.entry(
	@DrawableRes icon: Int,
	@StringRes title: Int,
	route: String,
	summary: @Composable () -> String,
) = item { SettingsLink(title = title, route = route, caption = summary(), icon = icon) }

@Composable
private fun designSummary(): String {
	val preferences = koinInject<UserPreferences>()
	return stringResource(preferences[UserPreferences.appTheme].nameRes) + SEPARATOR +
		stringResource(R.string.pref_ui_scale_value, preferences[UserPreferences.uiScalePercent])
}

@Composable
private fun coversSummary(): String {
	val frame by koinInject<FocusFrameSettings>().choice
	val motion by koinInject<MotionSettings>().motion
	return "${stringResource(R.string.pref_focus_frame)}: ${stringResource(frame.style.nameRes)}" + SEPARATOR +
		stringResource(R.string.settings_covers_zoom, motion.cardZoom - 100)
}

@Composable
private fun screensaverSummary(): String {
	val preferences = koinInject<UserPreferences>()
	if (!preferences[UserPreferences.screensaverInAppEnabled]) return stringResource(R.string.player_off)
	val timeout = preferences[UserPreferences.screensaverInAppTimeout].milliseconds
	return getScreensaverTimeoutOptions().firstOrNull { (duration) -> duration == timeout }?.second.orEmpty()
}

@Composable
private fun homeSummary(): String {
	val preferences = koinInject<UserSettingPreferences>()
	return preferences.homesections
		.map { preferences[it] }
		.filter { it != HomeSectionType.NONE }
		.map { stringResource(it.nameRes) }
		.joinToString()
}

@Composable
private fun librariesSummary(): String {
	val repository = koinInject<UserViewsRepository>()
	val views by remember { repository.views }.collectAsState(remember { repository.knownViews })
	return views.mapNotNull { it.name }.joinToString()
}

@Composable
private fun playerSummary(): String {
	val context = LocalContext.current
	val external = koinInject<ExternalAppRepository>()
	val name = remember(context) { external.getCurrentExternalPlayerApp(context)?.loadLabel(context.packageManager)?.toString() }
	return name ?: stringResource(koinInject<UserPreferences>()[UserPreferences.playerControlsStyle].nameRes)
}

@Composable
private fun pictureSummary(): String {
	val preferences = koinInject<UserPreferences>()
	return listOfNotNull(
		getQualityProfiles(LocalContext.current)[preferences[UserPreferences.maxBitrate]],
		stringResource(preferences[UserPreferences.audioBehaviour].nameRes),
	).joinToString(SEPARATOR)
}

@Composable
private fun accountSummary(): String {
	val user by koinInject<UserRepository>().currentUser.collectAsState()
	val server by koinInject<ServerRepository>().currentServer.collectAsState()
	return listOfNotNull(user?.name, server?.name).joinToString(SEPARATOR)
}
