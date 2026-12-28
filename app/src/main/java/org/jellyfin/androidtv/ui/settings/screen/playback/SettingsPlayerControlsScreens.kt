package org.jellyfin.androidtv.ui.settings.screen.playback

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.PlayerChapterMarks
import org.jellyfin.androidtv.preference.constant.PlayerControlsStyle
import org.jellyfin.androidtv.preference.constant.PlayerDim
import org.jellyfin.androidtv.preference.constant.PlayerEndTime
import org.jellyfin.androidtv.preference.constant.PlayerHideAfter
import org.jellyfin.androidtv.preference.constant.PlayerPauseView
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.player.video.PlayerButton
import org.jellyfin.androidtv.ui.player.video.orderedPlayerButtons
import org.jellyfin.androidtv.ui.player.video.shownPlayerButtons
import org.jellyfin.androidtv.ui.player.video.storedPlayerButtons
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.settings.composable.SortableListButton
import org.jellyfin.androidtv.util.StoredOrder
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.preference.Preference
import org.jellyfin.preference.PreferenceEnum
import org.koin.compose.koinInject

/** What about the controls of the player has several choices. [key] names it in the route. */
enum class PlayerControlSetting(val key: String, @StringRes val title: Int) {
	STYLE("style", R.string.pref_player_style),
	PAUSE("pause", R.string.pref_player_pause),
	PAUSE_REWIND("pause-rewind", R.string.pref_player_pause_rewind),
	HIDE("hide", R.string.pref_player_hide_after),
	DIM("dim", R.string.pref_player_dim),
	END_TIME("end-time", R.string.pref_player_end_time),
	CHAPTERS("chapters", R.string.pref_player_chapters),
}

/** Look and behaviour of the controls in the video player. */
@Composable
fun SettingsPlayerControlsScreen() {
	val userPreferences = koinInject<UserPreferences>()

	SettingsColumn(
		title = stringResource(R.string.pref_player_controls),
		overline = stringResource(R.string.pref_player_and_controls),
		caption = stringResource(R.string.pref_player_controls_description),
	) {
		item { Choice(PlayerControlSetting.STYLE, UserPreferences.playerControlsStyle) { it.nameRes } }
		item { ButtonsEntry() }
		item { Choice(PlayerControlSetting.PAUSE, UserPreferences.playerPauseView) { it.nameRes } }
		item { PauseRewindEntry() }
		item { Switch(UserPreferences.playerStayWhilePaused, R.string.pref_player_stay_paused, R.string.pref_player_stay_paused_description) }
		item { Choice(PlayerControlSetting.HIDE, UserPreferences.playerHideAfter) { it.nameRes } }
		item { Choice(PlayerControlSetting.DIM, UserPreferences.playerDim) { it.nameRes } }
		item { Choice(PlayerControlSetting.END_TIME, UserPreferences.playerEndTime) { it.nameRes } }
		item { Choice(PlayerControlSetting.CHAPTERS, UserPreferences.playerChapterMarks) { it.nameRes } }
		item { Switch(UserPreferences.playerSeekPreview, R.string.pref_player_seek_preview, R.string.pref_player_seek_preview_description) }
		item { ClockSwitch() }
	}
}

@Composable
private fun <T : Enum<T>> Choice(setting: PlayerControlSetting, preference: Preference<T>, name: (T) -> Int) {
	val router = LocalRouter.current
	val value by rememberPreference(koinInject<UserPreferences>(), preference)
	ListButton(
		headingContent = { Text(stringResource(setting.title)) },
		captionContent = { Text(stringResource(name(value))) },
		onClick = { router.push(Routes.PLAYBACK_CONTROL, mapOf("setting" to setting.key)) },
		modifier = Modifier.focusKey("player_${setting.key}"),
	)
}

private val pauseRewindSeconds = listOf(0, 2, 5, 10, 15)

@Composable
private fun pauseRewindText(seconds: Int) =
	if (seconds == 0) stringResource(R.string.player_off) else TimeUtils.formatSeconds(LocalContext.current, seconds)

@Composable
private fun PauseRewindEntry() {
	val router = LocalRouter.current
	val seconds by rememberPreference(koinInject<UserPreferences>(), UserPreferences.playerPauseRewind)
	ListButton(
		headingContent = { Text(stringResource(R.string.pref_player_pause_rewind)) },
		captionContent = { Text(pauseRewindText(seconds)) },
		onClick = { router.push(Routes.PLAYBACK_CONTROL, mapOf("setting" to PlayerControlSetting.PAUSE_REWIND.key)) },
		modifier = Modifier.focusKey("player_${PlayerControlSetting.PAUSE_REWIND.key}"),
	)
}

@Composable
private fun PauseRewindChoices() {
	val router = LocalRouter.current
	var value by rememberPreference(koinInject<UserPreferences>(), UserPreferences.playerPauseRewind)
	SettingsColumn(
		title = stringResource(R.string.pref_player_pause_rewind),
		overline = stringResource(R.string.pref_player_controls),
	) {
		items(pauseRewindSeconds) { seconds ->
			ListButton(
				headingContent = { Text(pauseRewindText(seconds)) },
				trailingContent = { RadioButton(checked = value == seconds) },
				onClick = {
					value = seconds
					router.back()
				},
				modifier = Modifier.focusKey("pause_rewind_$seconds", initialFocus = value == seconds),
			)
		}
	}
}

@Composable
private fun ButtonsEntry() {
	val router = LocalRouter.current
	val userPreferences = koinInject<UserPreferences>()
	val style by rememberPreference(userPreferences, UserPreferences.playerControlsStyle)
	// All of them are in the drawer of that style
	val drawer = style == PlayerControlsStyle.DRAWER
	ListButton(
		headingContent = { Text(stringResource(R.string.pref_player_buttons)) },
		captionContent = { Text(stringResource(R.string.pref_player_buttons_description)) },
		enabled = !drawer,
		onClick = { router.push(Routes.PLAYBACK_CONTROL_BUTTONS) },
		modifier = Modifier.focusKey(Routes.PLAYBACK_CONTROL_BUTTONS),
	)
}

/** The clock of the player, which "Show clock" for the whole app can overrule. */
@Composable
private fun ClockSwitch() {
	val behavior by rememberPreference(koinInject<UserPreferences>(), UserPreferences.clockBehavior)
	val hint = when {
		behavior.inVideo -> null
		else -> stringResource(R.string.pref_player_clock_overruled, stringResource(R.string.pref_clock_display), stringResource(behavior.nameRes))
	}
	Switch(UserPreferences.playerClock, R.string.pref_player_clock, R.string.pref_player_clock_description, hint)
}

/** [hint] replaces the [description] while the switch has no effect. */
@Composable
private fun Switch(preference: Preference<Boolean>, @StringRes title: Int, @StringRes description: Int, hint: String? = null) {
	var checked by rememberPreference(koinInject<UserPreferences>(), preference)
	ListButton(
		headingContent = { Text(stringResource(title)) },
		captionContent = { Text(hint ?: stringResource(description)) },
		trailingContent = { Checkbox(checked = checked) },
		onClick = { checked = !checked },
		modifier = Modifier.focusKey(preference.key),
	)
}

/** The choices of one [setting]. */
@Composable
fun SettingsPlayerControlScreen(setting: PlayerControlSetting) = when (setting) {
	PlayerControlSetting.STYLE -> Choices(setting, UserPreferences.playerControlsStyle, PlayerControlsStyle.entries) { it.descriptionRes }
	PlayerControlSetting.PAUSE -> Choices(setting, UserPreferences.playerPauseView, PlayerPauseView.entries)
	PlayerControlSetting.PAUSE_REWIND -> PauseRewindChoices()
	PlayerControlSetting.HIDE -> Choices(setting, UserPreferences.playerHideAfter, PlayerHideAfter.entries)
	PlayerControlSetting.DIM -> Choices(setting, UserPreferences.playerDim, PlayerDim.entries)
	PlayerControlSetting.END_TIME -> Choices(setting, UserPreferences.playerEndTime, PlayerEndTime.entries)
	PlayerControlSetting.CHAPTERS -> Choices(setting, UserPreferences.playerChapterMarks, PlayerChapterMarks.entries)
}

@Composable
private fun <T> Choices(setting: PlayerControlSetting, preference: Preference<T>, entries: List<T>, description: ((T) -> Int)? = null)
	where T : Enum<T>, T : PreferenceEnum {
	val router = LocalRouter.current
	var value by rememberPreference(koinInject<UserPreferences>(), preference)

	SettingsColumn(
		title = stringResource(setting.title),
		overline = stringResource(R.string.pref_player_controls),
	) {
		items(entries) { entry ->
			ListButton(
				headingContent = { Text(stringResource(entry.nameRes)) },
				captionContent = description?.let { { Text(stringResource(it(entry))) } },
				trailingContent = { RadioButton(checked = value == entry) },
				onClick = {
					value = entry
					router.back()
				},
				modifier = Modifier.focusKey("${setting.key}_$entry", initialFocus = value == entry),
			)
		}
	}
}

/** Which buttons are in the bar and in what order. The others are behind "more". */
@Composable
fun SettingsPlayerButtonsScreen() {
	val userPreferences = koinInject<UserPreferences>()
	var order by rememberPreference(userPreferences, UserPreferences.playerButtonsOrder)
	var stored by rememberPreference(userPreferences, UserPreferences.playerButtonsShown)
	val buttons = orderedPlayerButtons(order)
	val shown = shownPlayerButtons(stored)

	SettingsColumn(
		title = stringResource(R.string.pref_player_buttons),
		overline = stringResource(R.string.pref_player_controls),
		caption = stringResource(R.string.sortable_hint),
	) {
		itemsIndexed(buttons, key = { _, button -> button.name }) { index, button ->
			SortableListButton(
				index = index,
				checked = button in shown,
				onMove = { by ->
					val to = (index + by).coerceIn(buttons.indices)
					order = StoredOrder.serialize(buttons.toMutableList().apply { add(to, removeAt(index)) }.map(PlayerButton::name))
				},
				onClick = { stored = storedPlayerButtons(if (button in shown) shown - button else shown + button) },
				headingContent = { Text(stringResource(button.text)) },
				modifier = Modifier.focusKey("player_button_${button.name}"),
			)
		}
	}
}
