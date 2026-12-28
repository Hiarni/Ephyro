package org.jellyfin.androidtv.ui.player.video

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.constant.FocusFrameStyle
import org.jellyfin.androidtv.preference.constant.PlayerControlsStyle
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.focus.FocusFrameSettings
import org.jellyfin.androidtv.ui.base.focus.focusFrame
import org.koin.compose.koinInject

private val ButtonSize = 40.dp
private val PlaySize = 48.dp
private val IconSize = 22.dp
val PlayerBarHeight = PlaySize

/** The buttons of the bar: those of the transport, then what the user put there, "more" last. */
data class PlayerBarItems(val transport: List<PlayerBarItem>, val options: List<PlayerBarItem>)

/** What the playing video has to choose from. */
data class PlayerAbilities(
	val live: Boolean = false,
	val hasNext: Boolean = false,
	val hasPrevious: Boolean = false,
	val subtitles: Boolean = false,
	val audio: Boolean = false,
	val chapters: Boolean = false,
	val previousChannel: Boolean = false,
	val record: Boolean = false,
) {
	fun has(button: PlayerButton): Boolean = when (button) {
		PlayerButton.SUBTITLES -> subtitles
		PlayerButton.AUDIO -> audio
		PlayerButton.CHAPTERS -> chapters
		// A broadcast can't run ahead of itself, and the server decides about its quality
		PlayerButton.SPEED, PlayerButton.QUALITY -> !live
		PlayerButton.SLEEP_TIMER, PlayerButton.ZOOM, PlayerButton.NIGHT_MODE, PlayerButton.INFO -> true
	}
}

fun playerBarItems(options: PlayerControlOptions, abilities: PlayerAbilities): PlayerBarItems {
	val transport = buildList {
		if (abilities.live) {
			add(PlayerTransport.PLAY)
			if (abilities.previousChannel) add(PlayerTransport.PREVIOUS_CHANNEL)
			add(PlayerTransport.CHANNELS)
			add(PlayerTransport.GUIDE)
			if (abilities.record) add(PlayerTransport.RECORD)
		} else {
			if (abilities.hasPrevious) add(PlayerTransport.PREVIOUS)
			add(PlayerTransport.REWIND)
			add(PlayerTransport.PLAY)
			add(PlayerTransport.FORWARD)
			if (abilities.hasNext) add(PlayerTransport.NEXT)
		}
	}
	val choices = when (options.style) {
		PlayerControlsStyle.DRAWER -> listOf(PlayerTransport.SETTINGS)
		PlayerControlsStyle.INFO, PlayerControlsStyle.CINEMA -> 
			options.barButtons.filter(abilities::has) + listOfNotNull(PlayerTransport.MORE.takeIf { playerMenuItems(options, abilities).isNotEmpty() })
	}
	return PlayerBarItems(transport, choices)
}

/** Everything behind "more": in the style with the drawer all of it, else what is not in the bar. */
fun playerMenuItems(options: PlayerControlOptions, abilities: PlayerAbilities): List<PlayerButton> {
	val buttons = if (options.style == PlayerControlsStyle.DRAWER) options.barButtons + options.menuButtons else options.menuButtons
	return buttons.filter(abilities::has)
}

/** The focus of the controls: where it is, and where it returns to after a menu. */
@Stable
class PlayerFocus {
	private val requesters = mutableMapOf<Any, FocusRequester>()
	var last: Any = PlayerTransport.PLAY

	fun requester(key: Any) = requesters.getOrPut(key) { FocusRequester() }

	/** To [last], or to play when that is gone. */
	fun restore() {
		if (!focus(last)) focus(PlayerTransport.PLAY)
	}

	fun toSkip() = focus(SKIP)

	private fun focus(key: Any) = runCatching { requester(key).requestFocus() }.getOrDefault(false)

	companion object {
		const val TIMELINE = "timeline"
		const val SKIP = "skip"
	}
}

@Composable
@Suppress("LongParameterList")
fun PlayerButtonRow(
	items: PlayerBarItems,
	options: PlayerControlOptions,
	paused: Boolean,
	recording: Boolean,
	focus: PlayerFocus,
	onClick: (PlayerBarItem) -> Unit,
	modifier: Modifier = Modifier,
) = Row(
	verticalAlignment = Alignment.CenterVertically,
	horizontalArrangement = when (options.style) {
		PlayerControlsStyle.DRAWER -> Arrangement.spacedBy(10.dp)
		else -> Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
	},
	modifier = modifier.fillMaxWidth().height(PlayerBarHeight),
) {
	for (item in items.transport) key(item) { BarButton(item, paused, recording, focus, onClick) }
	if (options.style != PlayerControlsStyle.DRAWER) Spacer(Modifier.width(26.dp))
	for (item in items.options) key(item) { BarButton(item, paused, recording, focus, onClick) }
}

@Composable
private fun RowScope.BarButton(
	item: PlayerBarItem,
	paused: Boolean,
	recording: Boolean,
	focus: PlayerFocus,
	onClick: (PlayerBarItem) -> Unit,
) {
	val isPlay = item == PlayerTransport.PLAY
	val icon = when {
		isPlay && !paused -> R.drawable.ic_pause
		item == PlayerTransport.RECORD && recording -> R.drawable.ic_record_red
		else -> item.icon
	}
	val text = if (isPlay && !paused) R.string.lbl_pause else item.text
	PlayerRoundButton(
		icon = icon,
		description = stringResource(text),
		filled = isPlay,
		// The red of a running recording is part of the picture
		tinted = icon != R.drawable.ic_record_red,
		onClick = { onClick(item) },
		modifier = Modifier
			.focusRequester(focus.requester(item))
			.onFocusChanged { if (it.isFocused) focus.last = item }
			// Right of the last button is the drawer
			.then(
				if (item != PlayerTransport.SETTINGS) Modifier else Modifier.onKeyEvent { event ->
					val native = event.nativeKeyEvent
					val opens = native.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && native.action == KeyEvent.ACTION_DOWN
					if (opens) onClick(item)
					opens
				}
			),
	)
}

/** A round button on the picture. The focus is the soft ring of the covers, or a bright ground where the user has no frames. */
@Composable
@Suppress("LongParameterList")
fun PlayerRoundButton(
	icon: Int,
	description: String,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	filled: Boolean = false,
	tinted: Boolean = true,
) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val look = koinInject<FocusFrameSettings>().look
	val bright = filled || (focused && look.value.style == FocusFrameStyle.OFF)
	val ground = when {
		bright -> if (focused || !filled) EphyroColors.Text else EphyroColors.Text.copy(alpha = 0.88f)
		focused -> Color.White.copy(alpha = 0.2f)
		else -> Color.Transparent
	}
	ButtonBase(
		onClick = onClick,
		interactionSource = interactionSource,
		shape = CircleShape,
		colors = ButtonDefaults.colors(
			containerColor = Color.Transparent,
			contentColor = EphyroColors.Text,
			focusedContainerColor = Color.Transparent,
			focusedContentColor = EphyroColors.Text,
		),
		modifier = modifier
			.size(if (filled) PlaySize else ButtonSize)
			.then(if (focused) Modifier.focusFrame(CircleShape, look) else Modifier),
	) {
		Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().background(ground, CircleShape)) {
			Icon(
				imageVector = ImageVector.vectorResource(icon),
				contentDescription = description,
				tint = when {
					!tinted -> Color.Unspecified
					bright -> EphyroColors.Background
					else -> EphyroColors.Text
				},
				modifier = Modifier.size(if (filled) 26.dp else IconSize),
			)
		}
	}
}
