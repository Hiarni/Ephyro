package org.jellyfin.androidtv.ui.settings.screen.playback

import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.rememberAsyncImagePainter
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.ExternalAppRepository
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.ui.base.LocalShapes
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.RangeControl
import org.jellyfin.androidtv.ui.base.list.ListControl
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.settings.composable.SettingsLink
import org.jellyfin.androidtv.ui.settings.composable.SettingsSwitch
import org.jellyfin.design.Tokens
import org.koin.compose.koinInject
import kotlin.math.roundToInt

/** The player: which one, its controls, and what happens before, between and after the videos. */
@Composable
fun SettingsPlaybackScreen() {
	val userPreferences = koinInject<UserPreferences>()
	val userSettingPreferences = koinInject<UserSettingPreferences>()

	SettingsColumn(
		title = stringResource(R.string.pref_player_and_controls),
		overline = stringResource(R.string.settings),
	) {
		group(R.string.settings_player)

		item {
			val context = LocalContext.current
			val externalAppRepository = koinInject<ExternalAppRepository>()
			val player = remember(context) { externalAppRepository.getCurrentExternalPlayerApp(context) }
			SettingsLink(
				title = R.string.playback_video_player,
				route = Routes.PLAYBACK_PLAYER,
				caption = remember(player) { player?.loadLabel(context.packageManager)?.toString() } ?: stringResource(R.string.app_name),
				trailingContent = {
					val icon = remember(player) { player?.loadIcon(context.packageManager) }
					Image(
						painter = rememberAsyncImagePainter(icon ?: R.mipmap.app_icon),
						contentDescription = null,
						modifier = Modifier
							.size(24.dp)
							.clip(LocalShapes.current.small)
					)
				},
			)
		}

		item {
			SettingsLink(
				title = R.string.pref_player_controls,
				route = Routes.PLAYBACK_CONTROLS,
				caption = stringResource(userPreferences[UserPreferences.playerControlsStyle].nameRes),
			)
		}

		item {
			var skipForwardLength by rememberPreference(userSettingPreferences, UserSettingPreferences.skipForwardLength)
			val interactionSource = remember { MutableInteractionSource() }

			ListControl(
				headingContent = { Text(stringResource(R.string.skip_forward_length)) },
				interactionSource = interactionSource,
				modifier = Modifier.focusKey("skip_forward_length")
			) {
				Row(
					verticalAlignment = Alignment.CenterVertically,
				) {
					RangeControl(
						modifier = Modifier
							.height(4.dp)
							.weight(1f),
						interactionSource = interactionSource,
						// 5 - 30 seconds with 5 second increment
						min = 5_000f,
						max = 30_000f,
						stepForward = 5_000f,
						value = skipForwardLength.toFloat(),
						onValueChange = { skipForwardLength = it.roundToInt() }
					)

					Spacer(Modifier.width(Tokens.Space.spaceSm))

					Box(
						modifier = Modifier.sizeIn(minWidth = 32.dp),
						contentAlignment = Alignment.CenterEnd
					) {
						Text("${skipForwardLength / 1000}s")
					}
				}
			}
		}

		item {
			SettingsLink(
				title = R.string.lbl_resume_preroll,
				route = Routes.PLAYBACK_RESUME_SUBTRACT_DURATION,
				caption = getResumeSubtractDurationOptions()[userPreferences[UserPreferences.resumeSubtractDuration]],
			)
		}

		group(R.string.settings_player_flow)

		item {
			SettingsLink(
				title = R.string.pref_playback_next_up,
				route = Routes.PLAYBACK_NEXT_UP,
				caption = stringResource(userPreferences[UserPreferences.nextUpBehavior].nameRes),
			)
		}

		item {
			SettingsLink(
				title = R.string.pref_playback_media_segments,
				route = Routes.PLAYBACK_MEDIA_SEGMENTS,
				caption = stringResource(R.string.settings_skip_segments_caption),
			)
		}

		item {
			SettingsLink(
				title = R.string.pref_playback_inactivity_prompt,
				route = Routes.PLAYBACK_INACTIVITY_PROMPT,
				caption = stringResource(userPreferences[UserPreferences.stillWatchingBehavior].nameRes),
			)
		}

		item { SettingsSwitch(UserPreferences.cinemaModeEnabled, R.string.pref_prerolls_enabled, R.string.pref_prerolls_enabled_description) }

		group(R.string.settings_player_watched)

		item { SettingsSwitch(UserPreferences.markFilmsWatched, R.string.pref_mark_films_watched, R.string.pref_mark_films_watched_description) }
		item { SettingsSwitch(UserPreferences.markEpisodesWatched, R.string.pref_mark_episodes_watched, R.string.pref_mark_episodes_watched_description) }

		item {
			SettingsLink(
				title = R.string.pref_watched_badge_link,
				route = Routes.CUSTOMIZATION_BADGES,
				caption = stringResource(R.string.pref_watched_badge_link_description),
			)
		}
	}
}
