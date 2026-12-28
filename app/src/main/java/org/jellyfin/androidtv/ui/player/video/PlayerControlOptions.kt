package org.jellyfin.androidtv.ui.player.video

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.PlayerChapterMarks
import org.jellyfin.androidtv.preference.constant.PlayerControlsStyle
import org.jellyfin.androidtv.preference.constant.PlayerDim
import org.jellyfin.androidtv.preference.constant.PlayerEndTime
import org.jellyfin.androidtv.preference.constant.PlayerHideAfter
import org.jellyfin.androidtv.preference.constant.PlayerPauseView
import org.jellyfin.androidtv.util.StoredOrder
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Something in the button row of the controls. */
sealed interface PlayerBarItem {
	val icon: Int
	val text: Int
}

/** The buttons that are always where they are. */
enum class PlayerTransport(@DrawableRes override val icon: Int, @StringRes override val text: Int) : PlayerBarItem {
	PREVIOUS(R.drawable.ic_previous, R.string.lbl_prev_item),
	REWIND(R.drawable.ic_rewind, R.string.rewind),
	PLAY(R.drawable.ic_play, R.string.lbl_play),
	FORWARD(R.drawable.ic_fast_forward, R.string.fast_forward),
	NEXT(R.drawable.ic_next, R.string.lbl_next_item),
	PREVIOUS_CHANNEL(R.drawable.ic_previous_episode, R.string.player_previous_channel),
	CHANNELS(R.drawable.ic_tv, R.string.player_channels),
	GUIDE(R.drawable.ic_tv_guide, R.string.lbl_live_tv_guide),
	RECORD(R.drawable.ic_record, R.string.lbl_record),
	MORE(R.drawable.ic_more, R.string.player_more),

	/** [MORE] of the style with the drawer. */
	SETTINGS(R.drawable.ic_settings, R.string.player_settings),
}

/** The buttons a user can put into the bar or leave to the "more" menu, in their default order. */
enum class PlayerButton(@DrawableRes override val icon: Int, @StringRes override val text: Int) : PlayerBarItem {
	SUBTITLES(R.drawable.ic_select_subtitle, R.string.player_subtitles),
	AUDIO(R.drawable.ic_select_audio, R.string.player_audio),
	SLEEP_TIMER(R.drawable.ic_sleep_timer, R.string.sleep_timer),
	CHAPTERS(R.drawable.ic_select_chapter, R.string.lbl_chapters),
	SPEED(R.drawable.ic_playback_speed, R.string.player_speed),
	QUALITY(R.drawable.ic_select_quality, R.string.player_quality),
	ZOOM(R.drawable.ic_aspect_ratio, R.string.lbl_zoom),
	NIGHT_MODE(R.drawable.ic_moon, R.string.player_night_mode),
	INFO(R.drawable.ic_info, R.string.playback_info),
	;

	companion object {
		/** In the bar unless the user says otherwise. */
		val inBar = setOf(SUBTITLES, AUDIO, SLEEP_TIMER)
	}
}

/** What a paused video shows, with [PlayerPauseView.STYLE] resolved. */
enum class PauseLook {
	NONE,
	SLIM,
	BAR,
	INFO,
	;

	/** The controls open by themselves with the pause. */
	val opensControls get() = this == BAR || this == INFO
}

/** The settings of the controls, read once when the player opens. */
@Immutable
data class PlayerControlOptions(
	val style: PlayerControlsStyle = PlayerControlsStyle.INFO,
	val pauseView: PlayerPauseView = PlayerPauseView.STYLE,
	val hideAfter: Duration = PlayerHideAfter.MEDIUM.seconds.seconds,
	/** The bar or page of a paused video stays until a key is pressed. */
	val stayWhilePaused: Boolean = true,
	val dim: PlayerDim = PlayerDim.MEDIUM,
	val endTime: PlayerEndTime = PlayerEndTime.REMAINING,
	val clock: Boolean = true,
	val chapterMarks: PlayerChapterMarks = PlayerChapterMarks.NOTCHES_PREVIEW,
	val seekPreview: Boolean = true,
	/** The buttons in the bar, in their order. */
	val barButtons: List<PlayerButton> = PlayerButton.entries.filter { it in PlayerButton.inBar },
	/** The others, for the "more" menu. */
	val menuButtons: List<PlayerButton> = PlayerButton.entries - PlayerButton.inBar,
) {
	val pauseLook: PauseLook get() = when (pauseView) {
		PlayerPauseView.STYLE -> if (style == PlayerControlsStyle.INFO) PauseLook.INFO else PauseLook.BAR
		PlayerPauseView.SLIM -> PauseLook.SLIM
		PlayerPauseView.BAR -> PauseLook.BAR
		PlayerPauseView.INFO -> PauseLook.INFO
		PlayerPauseView.NONE -> PauseLook.NONE
	}

	companion object {
		fun of(userPreferences: UserPreferences): PlayerControlOptions {
			val buttons = orderedPlayerButtons(userPreferences[UserPreferences.playerButtonsOrder])
			val shown = shownPlayerButtons(userPreferences[UserPreferences.playerButtonsShown])
			return PlayerControlOptions(
				style = userPreferences[UserPreferences.playerControlsStyle],
				pauseView = userPreferences[UserPreferences.playerPauseView],
				hideAfter = userPreferences[UserPreferences.playerHideAfter].seconds.seconds,
				stayWhilePaused = userPreferences[UserPreferences.playerStayWhilePaused],
				dim = userPreferences[UserPreferences.playerDim],
				endTime = userPreferences[UserPreferences.playerEndTime],
				clock = userPreferences[UserPreferences.playerClock] &&
					userPreferences[UserPreferences.clockBehavior].inVideo,
				chapterMarks = userPreferences[UserPreferences.playerChapterMarks],
				seekPreview = userPreferences[UserPreferences.playerSeekPreview],
				barButtons = buttons.filter { it in shown },
				menuButtons = buttons.filter { it !in shown },
			)
		}
	}
}

/** All buttons in the [stored] order. */
fun orderedPlayerButtons(stored: String): List<PlayerButton> =
	StoredOrder.apply(PlayerButton.entries, StoredOrder.parse(stored)) { it.name }

/** The buttons in the bar as [stored]; "-" stands for none, nothing stored for the default. */
fun shownPlayerButtons(stored: String): Set<PlayerButton> = when {
	stored.isBlank() -> PlayerButton.inBar
	else -> StoredOrder.parse(stored).mapNotNullTo(mutableSetOf()) { name -> PlayerButton.entries.firstOrNull { it.name == name } }
}

/** What to store for the buttons [shown] in the bar. */
fun storedPlayerButtons(shown: Set<PlayerButton>): String =
	if (shown.isEmpty()) "-" else StoredOrder.serialize(PlayerButton.entries.filter { it in shown }.map { it.name })
