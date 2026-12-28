package org.jellyfin.androidtv.ui.player.video

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.playback.jellyfin.mediasegment.MediaSegmentAskEvent
import org.jellyfin.playback.jellyfin.mediasegment.MediaSegmentService
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.extensions.ticks
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.focus.FocusFrameSettings
import org.jellyfin.androidtv.ui.base.focus.focusFrame
import org.koin.compose.koinInject

/** An offer goes away by itself after this time. */
private val OfferTime = 8.seconds

/** A jump over less than this is not worth it. */
private val MinSkip = 1.seconds

/** How long a skip from [position] to [end] is offered; zero when it is not worth it any more. */
fun skipOfferTime(position: Duration, end: Duration): Duration = (end - MinSkip - position).coerceIn(Duration.ZERO, OfferTime)

/** Tells [state] when a part of the video can be skipped. */
@Composable
fun FollowSkipOffers(session: PlayerSession, state: PlayerControlState) = LaunchedEffect(session, state) {
	session.playbackManager.getService<MediaSegmentService>()?.askToSkip?.collect { event ->
		when (event) {
			is MediaSegmentAskEvent.Show -> {
				val time = skipOfferTime(session.position, event.segment.endTicks.ticks)
				if (time > Duration.ZERO) {
					session.offeredSegment = event.segment
					state.offerSkip(time)
				}
			}
			is MediaSegmentAskEvent.Hide -> if (session.offeredSegment?.id == event.segment.id) {
				session.offeredSegment = null
				state.withdrawSkip()
			}
		}
	}
}

/** The kind of the part the video is in, null outside of one. Asks the player while [visible]. */
@Composable
fun rememberSkippable(session: PlayerSession, visible: Boolean): MediaSegmentType? {
	val type by produceState<MediaSegmentType?>(null, session, visible) {
		while (visible) {
			value = session.skippable?.type
			delay(SKIPPABLE_UPDATE_MS)
		}
	}
	return type
}

private const val SKIPPABLE_UPDATE_MS = 500L

private val MediaSegmentType?.skipText: Int
	get() = when (this) {
		MediaSegmentType.INTRO -> R.string.player_skip_intro
		MediaSegmentType.RECAP -> R.string.player_skip_recap
		MediaSegmentType.PREVIEW -> R.string.player_skip_preview
		MediaSegmentType.OUTRO -> R.string.player_skip_outro
		MediaSegmentType.COMMERCIAL -> R.string.player_skip_commercial
		else -> R.string.segment_action_skip
	}

/** The button for the part the video is in, above the end of the controls. */
@Composable
fun SkipButton(type: MediaSegmentType, onClick: () -> Unit, modifier: Modifier = Modifier) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val look = koinInject<FocusFrameSettings>().look
	ButtonBase(
		onClick = onClick,
		interactionSource = interactionSource,
		shape = CircleShape,
		colors = ButtonDefaults.colors(
			containerColor = EphyroColors.Surface.copy(alpha = 0.92f),
			contentColor = EphyroColors.Text,
			focusedContainerColor = EphyroColors.Text,
			focusedContentColor = EphyroColors.Background,
		),
		modifier = modifier.then(if (focused) Modifier.focusFrame(CircleShape, look) else Modifier),
	) {
		Row(
			horizontalArrangement = Arrangement.spacedBy(8.dp),
			verticalAlignment = Alignment.CenterVertically,
			modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
		) {
			val color = if (focused) EphyroColors.Background else EphyroColors.Text
			Icon(ImageVector.vectorResource(R.drawable.ic_next), contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
			PlayerText(stringResource(type.skipText), 15, color = color)
		}
	}
}

/** "OK · Intro überspringen". */
@Composable
fun SkipOffer(type: MediaSegmentType?, modifier: Modifier = Modifier) = Row(
	horizontalArrangement = Arrangement.spacedBy(10.dp),
	verticalAlignment = Alignment.CenterVertically,
	modifier = modifier
		.background(EphyroColors.Background.copy(alpha = 0.82f), CircleShape)
		.padding(horizontal = 18.dp, vertical = 11.dp),
) {
	Icon(
		imageVector = ImageVector.vectorResource(R.drawable.ic_control_select),
		contentDescription = null,
		tint = PlayerProgressColor,
		modifier = Modifier.size(20.dp),
	)
	PlayerText(
		text = stringResource(type.skipText),
		size = 16,
	)
}
