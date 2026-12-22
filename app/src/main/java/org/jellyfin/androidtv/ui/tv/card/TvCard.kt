package org.jellyfin.androidtv.ui.tv.card

import android.view.KeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Badge
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Seekbar
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.design.Tokens

/** Zoom of the focused card, as `card_scale_focus` (115 %) in the leanback rows. */
const val CARD_FOCUS_SCALE = 1.15f
private const val FOCUS_ANIMATION_MS = 150
private val FocusFrameColor = EphyroColors.Text.copy(alpha = 0.45f)
private val FocusFrameWidth = 1.5.dp
private val Space = Tokens.Space.spaceXs
private val TitleStyle = TextStyle(color = Tokens.Color.colorGrey100, fontSize = 12.sp, textAlign = TextAlign.Center)
private val SubtitleStyle = TextStyle(color = Tokens.Color.colorGrey300, fontSize = 10.sp, textAlign = TextAlign.Center)
private val OverlayTitleStyle = TextStyle(color = Tokens.Color.colorWhite, textAlign = TextAlign.Center)

/**
 * A card for TV rows and grids, as the leanback CardPresenter draws it, but built so that moving the focus costs
 * little: the focus is kept in one state that only the zoom (graphics layer), the frame (draw phase), the drawing order
 * (placement) and the small title composable read. A card never recomposes as a whole when the focus moves, and an
 * unfocused card composes no text at all; its text space is reserved so rows keep their height.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvCard(
	model: CardModel,
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	onFocused: () -> Unit = {},
	onMenu: () -> Unit = {},
	onPlay: () -> Boolean = { false },
	focusScale: Float = CARD_FOCUS_SCALE,
) {
	val environment = LocalCardEnvironment.current
	val shape = environment.coverShape
	val focused = remember { mutableStateOf(false) }
	val scale = remember { Animatable(1f) }
	val scope = rememberCoroutineScope()
	val interactionSource = remember { MutableInteractionSource() }

	Column(
		modifier = modifier
			.focusedOnTop(focused)
			.graphicsLayer {
				scaleX = scale.value
				scaleY = scale.value
			}
			.onFocusChanged { state ->
				if (state.isFocused == focused.value) return@onFocusChanged
				focused.value = state.isFocused
				if (state.isFocused) onFocused()
				scope.launch {
					scale.animateTo(
						if (state.isFocused) focusScale else 1f,
						tween(FOCUS_ANIMATION_MS, easing = FastOutSlowInEasing),
					)
				}
			}
			.onKeyEvent { event ->
				val native = event.nativeKeyEvent
				when (native.keyCode) {
					KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BUTTON_Y -> {
						if (native.action == KeyEvent.ACTION_UP) onMenu()
						true
					}

					// Down and up both stay with a playable card, so nothing else reacts to half a key press
					KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> when {
						!model.playable -> false
						native.action == KeyEvent.ACTION_UP -> onPlay()
						else -> true
					}

					else -> false
				}
			}
			// Clickables only take the focus outside touch mode; like the leanback cards they must also take it after a
			// tap (touch remotes, adb input), or the screen opens with nothing selected
			.focusProperties { canFocus = true }
			.combinedClickable(
				interactionSource = interactionSource,
				indication = null,
				onLongClick = onMenu,
				onClick = onClick,
			)
			.width(model.widthDp.dp),
	) {
		Box(
			modifier = Modifier
				.size(model.widthDp.dp, model.heightDp.dp)
				.focusFrame(focused, shape),
		) {
			CardImageContent(model, shape)
			if (model.hasOverlay) CardOverlay(model, focused)
		}

		if (model.preview && (model.title != null || model.subtitle != null)) CardPreviewText(model, focused)
	}
}

private val CardModel.hasOverlay: Boolean
	get() = liveProgress || progress != null || overlayTitle || favorite || watched || unplayedCount > 0 ||
		recording != CardRecording.NONE

@Composable
private fun CardImageContent(model: CardModel, shape: CornerBasedShape) {
	when {
		model.imageUrl != null -> CardCover(
			url = model.imageUrl,
			blurHash = model.blurHash,
			aspectRatio = model.widthDp / model.heightDp,
			fit = model.fit,
			shape = shape,
			modifier = Modifier.fillMaxSize(),
		)

		model.buttonImageRes != null -> Image(
			painter = painterResource(model.buttonImageRes),
			contentDescription = null,
			modifier = Modifier.fillMaxSize(),
		)

		else -> Box(
			modifier = Modifier
				.fillMaxSize()
				.background(JellyfinTheme.colorScheme.surface, shape),
			contentAlignment = Alignment.Center,
		) {
			Image(
				painter = painterResource(model.iconRes),
				contentDescription = null,
				modifier = Modifier.fillMaxSize(0.4f),
			)
		}
	}
}

@Composable
private fun CardOverlay(model: CardModel, focused: MutableState<Boolean>) {
	Box(
		modifier = Modifier
			.fillMaxSize()
			.padding(Space),
	) {
		if (model.recording != CardRecording.NONE || model.favorite) {
			Column(
				modifier = Modifier.align(Alignment.TopStart),
				verticalArrangement = Arrangement.spacedBy(Space),
			) {
				if (model.recording != CardRecording.NONE) Icon(
					imageVector = ImageVector.vectorResource(R.drawable.ic_record_series),
					contentDescription = null,
					tint = if (model.recording == CardRecording.SERIES) Tokens.Color.colorRed600 else Tokens.Color.colorGrey100,
					modifier = Modifier.size(24.dp),
				)
				if (model.favorite) Icon(
					imageVector = ImageVector.vectorResource(R.drawable.ic_heart),
					contentDescription = null,
					tint = Tokens.Color.colorRed500,
					modifier = Modifier.size(24.dp),
				)
			}
		}

		if (model.watched) {
			Badge(modifier = Modifier.align(Alignment.TopEnd).size(24.dp)) {
				Icon(
					imageVector = ImageVector.vectorResource(R.drawable.ic_watch),
					contentDescription = null,
					modifier = Modifier.size(12.dp),
				)
			}
		} else if (model.unplayedCount > 0) {
			Badge(modifier = Modifier.align(Alignment.TopEnd).sizeIn(minWidth = 24.dp, minHeight = 24.dp)) {
				Text(text = model.unplayedCount.toString())
			}
		}

		Column(
			modifier = Modifier.align(Alignment.BottomCenter),
			verticalArrangement = Arrangement.spacedBy(Space),
		) {
			CardProgress(model)
			if (model.overlayTitle && model.title != null) CardOverlayTitle(model.title, focused)
		}
	}
}

@Composable
private fun CardProgress(model: CardModel) {
	val nowPlaying = LocalCardEnvironment.current.nowPlaying
	// Only compares ids here; the running progress itself is read by the bar while drawing
	val playing = model.liveProgress && model.itemId != null && nowPlaying.playingIdState.value == model.itemId
	if (!playing && model.progress == null) return

	Box(modifier = Modifier.padding(Space)) {
		Seekbar(
			progress = if (playing) nowPlaying.progress.floatValue else model.progress ?: 0f,
			enabled = false,
			modifier = Modifier
				.fillMaxWidth()
				.height(4.dp),
		)
	}
}

@Composable
private fun CardOverlayTitle(title: String, focused: MutableState<Boolean>) {
	if (!focused.value) return
	Box(
		modifier = Modifier
			.fillMaxWidth()
			.background(Tokens.Color.colorBluegrey900.copy(alpha = 0.6f), JellyfinTheme.shapes.extraSmall),
	) {
		BasicText(
			text = title,
			style = OverlayTitleStyle,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
			modifier = Modifier
				.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 0)
				.padding(Space),
		)
	}
}

/** Title and subtitle below the card: space always reserved, text only composed while the card is focused. */
@Composable
private fun CardPreviewText(model: CardModel, focused: MutableState<Boolean>) {
	val lines = LocalCardEnvironment.current.lineHeights
	val height = Space * 2 + Space +
		(if (model.title != null) lines.title else 0.dp) +
		(if (model.subtitle != null) lines.subtitle + (if (model.title != null) Space else 0.dp) else 0.dp)

	Box(modifier = Modifier.fillMaxWidth().height(height)) {
		if (focused.value) {
			Column(
				modifier = Modifier.padding(start = Space, end = Space, top = Space * 2, bottom = Space),
				verticalArrangement = Arrangement.spacedBy(Space),
			) {
				model.title?.let { PreviewLine(it, TitleStyle) }
				model.subtitle?.let { PreviewLine(it, SubtitleStyle) }
			}
		}
	}
}

@Composable
private fun PreviewLine(text: String, style: TextStyle) {
	BasicText(
		text = text,
		style = JellyfinTheme.typography.default.merge(style),
		maxLines = 1,
		overflow = TextOverflow.Ellipsis,
		modifier = Modifier
			.fillMaxWidth()
			.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 0),
	)
}

/** Draws the focused card after (above) its neighbours, so the zoom is never covered; read while placing only. */
private fun Modifier.focusedOnTop(focused: MutableState<Boolean>) = layout { measurable, constraints ->
	val placeable = measurable.measure(constraints)
	layout(placeable.width, placeable.height) {
		placeable.place(0, 0, zIndex = if (focused.value) 1f else 0f)
	}
}

/** The thin frame of the focused card in the cover's shape, drawn inside the card like Modifier.border. */
private fun Modifier.focusFrame(
	focused: MutableState<Boolean>,
	shape: CornerBasedShape,
) = drawWithCache {
	val stroke = FocusFrameWidth.toPx()
	val inset = stroke / 2
	val radius = shape.topStart.toPx(size, this).coerceAtLeast(0f)
	val frameSize = Size(size.width - stroke, size.height - stroke)
	onDrawWithContent {
		drawContent()
		if (focused.value) drawRoundRect(
			color = FocusFrameColor,
			topLeft = Offset(inset, inset),
			size = frameSize,
			cornerRadius = CornerRadius((radius - inset).coerceAtLeast(0f)),
			style = Stroke(stroke),
		)
	}
}
