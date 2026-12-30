package org.jellyfin.androidtv.ui.player.video

import android.view.KeyEvent
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.getQualityProfiles
import org.jellyfin.androidtv.data.model.ChapterItemInfo
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.ZoomMode
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.playback.SleepTimer
import org.jellyfin.androidtv.ui.player.base.PlayerZoomState
import org.jellyfin.androidtv.util.getTimeFormatter
import org.jellyfin.playback.core.mediastream.MediaStreamAudioTrack
import org.jellyfin.playback.core.mediastream.MediaStreamSubtitleTrack
import org.jellyfin.playback.jellyfin.track.PlaybackTracks
import org.jellyfin.playback.jellyfin.track.SUBTITLES_OFF
import org.jellyfin.sdk.model.extensions.ticks
import org.koin.compose.koinInject
import java.time.LocalDateTime
import java.time.ZoneId
import java.text.NumberFormat

private val RowShape = RoundedCornerShape(8.dp)
private val SlotSize = 20.dp

/** One line of a menu. [value] stands at its end: what is chosen there now. */
data class PlayerMenuRow(
	val label: String,
	val value: String? = null,
	val checked: Boolean = false,
	@DrawableRes val icon: Int? = null,
	val onClick: () -> Unit,
)

private fun MediaStreamAudioTrack.label() = title ?: language ?: codec.uppercase()
private fun MediaStreamSubtitleTrack.label() = title ?: language ?: codec.uppercase()

/** "1×", "1,25×". */
fun speedLabel(speed: Float): String = NumberFormat.getInstance().apply { maximumFractionDigits = 2 }.format(speed) + "×"

/** The lines of [menu] with what is chosen now. */
@Composable
@Suppress("LongParameterList", "LongMethod", "CyclomaticComplexMethod")
fun playerMenuRows(
	menu: PlayerMenu,
	buttons: List<PlayerButton>,
	session: PlayerSession,
	state: PlayerControlState,
	zoom: PlayerZoomState,
	chapters: List<ChapterItemInfo>,
	record: List<PlayerMenuRow>,
	search: SubtitleSearch,
	onButton: (PlayerButton) -> Unit,
): List<PlayerMenuRow> {
	val context = LocalContext.current
	val userPreferences = koinInject<UserPreferences>()
	val tracks by remember(session) { session.tracks?.tracks ?: MutableStateFlow(PlaybackTracks()) }.collectAsState()
	val speed by session.playbackManager.state.speed.collectAsState()
	var nightMode by remember { mutableStateOf(userPreferences[UserPreferences.audioNightMode]) }
	val off = stringResource(R.string.player_off)
	val on = stringResource(R.string.player_on)

	/** Every choice leads back to where the menu was opened. */
	fun choice(label: String, checked: Boolean, choose: () -> Unit) = PlayerMenuRow(label, checked = checked) {
		if (!checked) choose()
		state.closeMenu()
	}

	return when (menu) {
		PlayerMenu.MORE -> buttons.map { button ->
			val value = when (button) {
				PlayerButton.SUBTITLES -> tracks.subtitles.firstOrNull { it.index == tracks.selectedSubtitle }?.label() ?: off
				PlayerButton.AUDIO -> tracks.audio.firstOrNull { it.index == tracks.selectedAudio }?.label()
				PlayerButton.SLEEP_TIMER -> sleepTimerText(session.item?.id) ?: off
				PlayerButton.SPEED -> speedLabel(speed)
				PlayerButton.QUALITY -> getQualityProfiles(context)[userPreferences[UserPreferences.maxBitrate]]
				PlayerButton.ZOOM -> stringResource(zoom.mode.nameRes)
				PlayerButton.NIGHT_MODE -> if (nightMode) on else off
				PlayerButton.INFO -> if (state.infoVisible) on else off
				PlayerButton.CHAPTERS -> {
					val current = chapterAt(chapters.map { it.startPositionTicks.ticks }, session.position)
					stringResource(R.string.player_chapter_of, current.coerceAtLeast(0) + 1, chapters.size)
				}
			}
			PlayerMenuRow(stringResource(button.text), value, icon = button.icon) {
				if (button == PlayerButton.NIGHT_MODE) {
					session.toggleNightMode()
					nightMode = !nightMode
				} else {
					onButton(button)
				}
			}
		}

		PlayerMenu.SUBTITLES -> buildList {
			add(choice(off, tracks.selectedSubtitle == SUBTITLES_OFF) { session.tracks?.selectSubtitle(SUBTITLES_OFF) })
			for (track in tracks.subtitles) {
				add(choice(track.label(), track.index == tracks.selectedSubtitle) { session.tracks?.selectSubtitle(track.index) })
			}
			if (session.canShiftSubtitles) {
				add(PlayerMenuRow(stringResource(R.string.player_subtitle_shift), delayLabel(session.subtitleDelay), icon = R.drawable.ic_time) {
					state.open(PlayerLayer.SUBTITLE_SHIFT)
				})
			}
			if (search.available && !session.live) {
				add(PlayerMenuRow(stringResource(R.string.player_subtitle_search), icon = R.drawable.ic_search) {
					session.entry?.let(search::start)
					state.openMenu(PlayerMenu.SUBTITLE_SEARCH)
				})
			}
		}

		PlayerMenu.SUBTITLE_SEARCH -> subtitleSearchRows(search, session.entry, state)
		PlayerMenu.SUBTITLE_LANGUAGE -> subtitleLanguageRows(search, tracks.audio.map { it.language }, session.entry, state)

		PlayerMenu.AUDIO -> buildList {
			for (track in tracks.audio) {
				add(choice(track.label(), track.index == tracks.selectedAudio) { session.tracks?.selectAudio(track.index) })
			}
			if (session.canShiftAudio) {
				add(PlayerMenuRow(stringResource(R.string.player_subtitle_shift), delayLabel(session.audioDelay), icon = R.drawable.ic_time) {
					state.open(PlayerLayer.AUDIO_SHIFT)
				})
			}
		}

		PlayerMenu.SLEEP_TIMER -> buildList {
			val item = session.item
			add(choice(off, sleepTimerText(item?.id) == null) { SleepTimer.clear() })
			if (!session.live && item != null) {
				add(choice(stringResource(R.string.player_sleep_at_end), SleepTimer.endOfItemId == item.id) { SleepTimer.stopAtEndOf(item.id) })
			}
			for (minutes in SleepTimer.CHOICES_MINUTES) {
				add(choice(stringResource(R.string.sleep_timer_minutes, minutes), checked = false) { SleepTimer.start(minutes) })
			}
		}

		PlayerMenu.SPEED -> VideoSpeed.choices.map { choice -> choice(speedLabel(choice), choice == speed) { session.setSpeed(choice) } }

		PlayerMenu.QUALITY -> {
			val current = userPreferences[UserPreferences.maxBitrate]
			getQualityProfiles(context).map { (bitrate, name) -> choice(name, bitrate == current) { session.setQuality(bitrate) } }
		}

		PlayerMenu.RECORD -> record

		PlayerMenu.ZOOM -> ZoomMode.entries.map { mode -> choice(stringResource(mode.nameRes), mode == zoom.mode) { zoom.mode = mode } }
	}
}

/** "Pause um 23:10", null while no timer runs. One for the end of another item than [itemId] does not stop this one. */
@Composable
fun sleepTimerText(itemId: UUID?): String? {
	val deadline = SleepTimer.deadline
	val context = LocalContext.current
	return when {
		deadline != null -> {
			val time = context.getTimeFormatter().format(LocalDateTime.ofInstant(deadline, ZoneId.systemDefault()))
			stringResource(R.string.sleep_timer_pause_at, time)
		}
		itemId != null && SleepTimer.endOfItemId == itemId -> stringResource(R.string.sleep_timer_pause_at_end)
		else -> null
	}
}

fun PlayerMenu.title(drawer: Boolean): Int = when (this) {
	PlayerMenu.MORE -> if (drawer) R.string.player_settings else R.string.player_more
	PlayerMenu.SUBTITLES -> R.string.player_subtitles
	PlayerMenu.AUDIO -> R.string.player_audio
	PlayerMenu.SLEEP_TIMER -> R.string.sleep_timer
	PlayerMenu.SPEED -> R.string.player_speed
	PlayerMenu.QUALITY -> R.string.player_quality
	PlayerMenu.ZOOM -> R.string.lbl_zoom
	PlayerMenu.RECORD -> R.string.lbl_record
	PlayerMenu.SUBTITLE_SEARCH -> R.string.player_subtitle_search_title
	PlayerMenu.SUBTITLE_LANGUAGE -> R.string.player_subtitle_language_title
}

/**
 * The open menu: a small sheet above the end of the bar, or with [drawer] the whole side of the screen, which left closes. It is part
 * of the player and no window of its own, so the keys for playing go on working.
 */
@Composable
fun PlayerMenuPanel(
	menu: PlayerMenu,
	rows: List<PlayerMenuRow>,
	drawer: Boolean,
	onLeft: () -> Unit,
	modifier: Modifier = Modifier,
	/** Stands in the title. */
	about: String = "",
	/** The first one below what is always there. The menu begins anew when this changes: its lines were loaded. */
	firstRow: Int = 0,
) = key(menu, firstRow) {
	val initial = remember { rows.indexOfFirst { it.checked }.takeIf { it >= 0 } ?: firstRow }
	val initialFocus = remember { FocusRequester() }
	val listState = rememberLazyListState(initialFirstVisibleItemIndex = (initial - 2).coerceAtLeast(0))
	LaunchedEffect(Unit) {
		withFrameNanos { }
		runCatching { initialFocus.requestFocus() }
	}

	Column(
		modifier = modifier
			.background(
				color = if (drawer) EphyroColors.Background.copy(alpha = 0.94f) else EphyroColors.Surface.copy(alpha = 0.97f),
				shape = if (drawer) RoundedCornerShape(0.dp) else JellyfinTheme.shapes.medium,
			)
			.onKeyEvent { event ->
				val native = event.nativeKeyEvent
				val left = drawer && native.keyCode == KeyEvent.KEYCODE_DPAD_LEFT && native.action == KeyEvent.ACTION_DOWN
				if (left) onLeft()
				left
			}
			.focusProperties { onExit = { cancelFocusChange() } }
			.focusGroup(),
	) {
		Text(
			text = stringResource(menu.title(drawer), about).uppercase(),
			fontSize = 12.sp,
			fontWeight = FontWeight.Medium,
			letterSpacing = 1.sp,
			color = EphyroColors.TextMuted,
			modifier = Modifier.padding(start = 20.dp, top = if (drawer) 32.dp else 14.dp, bottom = 4.dp),
		)
		LazyColumn(state = listState, contentPadding = PaddingValues(start = 8.dp, end = 8.dp, bottom = 8.dp)) {
			itemsIndexed(rows) { index, row ->
				MenuRow(row, if (index == initial) Modifier.focusRequester(initialFocus) else Modifier)
			}
		}
	}
}

@Composable
private fun MenuRow(row: PlayerMenuRow, modifier: Modifier) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val muted = if (focused) EphyroColors.Background.copy(alpha = 0.7f) else EphyroColors.TextMuted
	ButtonBase(
		onClick = row.onClick,
		shape = RowShape,
		colors = ButtonDefaults.colors(
			containerColor = Color.Transparent,
			contentColor = JellyfinTheme.colorScheme.onButton,
			focusedContainerColor = JellyfinTheme.colorScheme.buttonFocused,
			focusedContentColor = JellyfinTheme.colorScheme.onButtonFocused,
		),
		interactionSource = interactionSource,
		modifier = modifier.fillMaxWidth().semantics { selected = row.checked },
	) {
		Row(
			horizontalArrangement = Arrangement.spacedBy(12.dp),
			verticalAlignment = Alignment.CenterVertically,
			modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
		) {
			Box(modifier = Modifier.size(SlotSize)) {
				val icon = row.icon ?: R.drawable.ic_check.takeIf { row.checked }
				if (icon != null) Icon(
					imageVector = ImageVector.vectorResource(icon),
					contentDescription = null,
					tint = if (focused) EphyroColors.Background else JellyfinTheme.colorScheme.selectionControlActive,
					modifier = Modifier.size(SlotSize),
				)
			}
			Text(text = row.label, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
			if (row.value != null) Text(
				text = row.value,
				fontSize = 13.sp,
				color = muted,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.widthIn(max = 150.dp),
			)
		}
	}
}
