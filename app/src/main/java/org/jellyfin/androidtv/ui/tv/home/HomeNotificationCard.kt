package org.jellyfin.androidtv.ui.tv.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.tv.card.CARD_FOCUS_SCALE
import org.jellyfin.androidtv.ui.tv.focus.focusAnchor

private val CardWidth = 300.dp

/** As tall as the covers of the home rows (CardListStyle.staticHeight), so the row lines up with the ones below. */
private val CardHeight = 150.dp
private val CardPadding = 16.dp
private val IconSize = 24.dp
private val FrameWidth = 1.5.dp
private const val FOCUS_ANIMATION_MS = 150
private const val MESSAGE_MAX_LINES = 5
private val FocusFrameColor = EphyroColors.Text.copy(alpha = 0.45f)

/** Focus look of one notification card: read only while placing and drawing, so a focus change does not recompose. */
@Stable
private class NotificationCardFocus {
	val focused = mutableStateOf(false)
	val scale = Animatable(1f)
}

/**
 * A notification on the home screen: a card on the surface with an info icon and the message, zoomed and framed like
 * the other cards when focused. OK removes it where it can be removed, which the card then says below the message.
 */
@Composable
fun HomeNotificationCard(
	card: NotificationCard,
	onFocused: () -> Unit,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
) {
	val focus = remember { NotificationCardFocus() }
	val scope = rememberCoroutineScope()
	val shape = JellyfinTheme.shapes.small
	val colors = JellyfinTheme.colorScheme
	val textStyle = JellyfinTheme.typography.default

	Row(
		modifier = modifier
			.layout { measurable, constraints ->
				val placeable = measurable.measure(constraints)
				layout(placeable.width, placeable.height) {
					placeable.placeWithLayer(0, 0, zIndex = if (focus.focused.value) 1f else 0f) {
						scaleX = focus.scale.value
						scaleY = focus.scale.value
					}
				}
			}
			.size(CardWidth, CardHeight)
			.drawWithContent {
				drawContent()
				if (focus.focused.value) {
					val stroke = FrameWidth.toPx()
					val inset = stroke / 2
					val radius = shape.topStart.toPx(size, this)
					drawRoundRect(
						color = FocusFrameColor,
						topLeft = Offset(inset, inset),
						size = Size(size.width - stroke, size.height - stroke),
						cornerRadius = CornerRadius((radius - inset).coerceAtLeast(0f)),
						style = Stroke(stroke),
					)
				}
			}
			.background(colors.surface, shape)
			.focusAnchor(card.key)
			.onFocusChanged { state ->
				if (state.isFocused == focus.focused.value) return@onFocusChanged
				focus.focused.value = state.isFocused
				scope.launch {
					focus.scale.animateTo(
						targetValue = if (state.isFocused) CARD_FOCUS_SCALE else 1f,
						animationSpec = tween(FOCUS_ANIMATION_MS, easing = FastOutSlowInEasing),
					)
				}
				if (state.isFocused) onFocused()
			}
			// No indication: the frame and the zoom show the focus, as on the other cards
			.then(
				if (card.dismissable) Modifier.clickable(interactionSource = null, indication = null, onClick = onClick)
				else Modifier.focusable()
			)
			.padding(CardPadding),
		horizontalArrangement = Arrangement.spacedBy(12.dp),
	) {
		Icon(
			painter = painterResource(R.drawable.ic_info),
			contentDescription = null,
			tint = EphyroColors.Violet,
			modifier = Modifier.size(IconSize),
		)
		Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
			BasicText(
				text = card.message,
				style = textStyle.copy(color = colors.onBackground, fontSize = 14.sp),
				maxLines = MESSAGE_MAX_LINES,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.weight(1f, fill = false),
			)
			if (card.dismissable) {
				BasicText(
					text = stringResource(R.string.home_notification_dismiss_hint),
					style = textStyle.copy(color = colors.listCaption, fontSize = 12.sp),
					maxLines = 1,
					overflow = TextOverflow.Ellipsis,
				)
			}
		}
	}
}
