package org.jellyfin.androidtv.ui.tv.card

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import org.jellyfin.design.Tokens
import kotlin.math.ceil

private const val TITLE_LINE_DP = 16f
private const val TITLE_SPACE_DP = 8
private val Space = Tokens.Space.spaceXs
private val RoundTextExtra = 10.dp
private val TitleStyle = TextStyle(color = Tokens.Color.colorGrey100, fontSize = 12.sp, textAlign = TextAlign.Center)
private val SubtitleStyle = TextStyle(color = Tokens.Color.colorGrey300, fontSize = 10.sp, textAlign = TextAlign.Center)
private val OverlayTitleStyle = TextStyle(color = Tokens.Color.colorWhite, textAlign = TextAlign.Center)

/**
 * A card for TV rows and grids, as the leanback CardPresenter draws it, but built so that a new card and a focus move
 * cost little: focus, keys, zoom, cover, badges and progress live in one modifier node ([TvCardElement]) that only
 * draws. A plain grid card is a single layout node; composables exist only for text (title on or below a focused card)
 * and for the rare card without an image URL. The text space below row cards is always reserved, so rows keep their
 * height, but unfocused cards compose no text.
 *
 * [onClick], [onMenu] (MENU, Y, holding OK) and [onPlay] (PLAY released) get a way to measure where the card is, for a menu
 * beside it that follows the card while a list still scrolls it into place (TvItemMenu); [takesPlay] is asked when PLAY goes down whether the card keeps the key or lets it travel on.
 */
@Composable
fun TvCard(
	model: CardModel,
	onClick: (TvMenuAnchorSource) -> Unit,
	modifier: Modifier = Modifier,
	onFocused: () -> Unit = {},
	onMenu: (TvMenuAnchorSource) -> Unit = {},
	onPlay: (TvMenuAnchorSource) -> Unit = {},
	takesPlay: () -> Boolean = { false },
) {
	val environment = LocalCardEnvironment.current
	val callbacks = CardCallbacks(onClick, onFocused, onMenu, onPlay, takesPlay)
	val preview = model.preview && (model.title != null || model.subtitle != null)
	val overlayTitle = model.overlayTitle && model.title != null
	val fallbackImage = model.imageUrl == null
	val zoom = remember { CardZoom() }

	val titleBelow = model.titleHeight > 0f

	if (!preview && !overlayTitle && !fallbackImage && !titleBelow) {
		// The common grid card: one leaf layout node
		Spacer(
			modifier = modifier
				.then(CardZoomElement(zoom))
				.then(TvCardElement(model, environment, zoom, callbacks, focusedState = null, overlayTitleHeight = null))
				.size(model.widthDp.dp, model.heightDp.dp),
		)
		return
	}

	val focused = remember { mutableStateOf(false) }
	val titleHeight = remember(overlayTitle) { if (overlayTitle) mutableFloatStateOf(0f) else null }
	Column(
		modifier = modifier
			.then(CardZoomElement(zoom))
			.then(TvCardElement(model, environment, zoom, callbacks, focused, titleHeight))
			.width(model.widthDp.dp),
	) {
		Box(modifier = Modifier.size(model.widthDp.dp, model.heightDp.dp)) {
			if (fallbackImage) CardFallbackImage(model)
			if (overlayTitle && titleHeight != null) {
				CardOverlayTitle(
					title = model.title.orEmpty(),
					focused = focused,
					height = titleHeight,
					modifier = Modifier
						.align(Alignment.BottomCenter)
						.padding(Space),
				)
			}
		}

		if (preview) CardPreviewText(model, focused)
		else if (titleBelow) CardTitleBelow(model, focused)
	}
}

/** Cards without an image URL: a button, or the item type's icon on the surface. */
@Composable
private fun CardFallbackImage(model: CardModel) {
	if (model.buttonText != null) {
		CardButton(model.buttonText, model.buttonImageRes)
		return
	}

	Box(
		modifier = Modifier
			.fillMaxSize()
			.background(JellyfinTheme.colorScheme.surface, LocalCardEnvironment.current.shape(model)),
		contentAlignment = Alignment.Center,
	) {
		Image(
			painter = painterResource(model.iconRes),
			contentDescription = null,
			modifier = Modifier.fillMaxSize(0.4f),
		)
	}
}

@Composable
private fun CardButton(text: String, @DrawableRes image: Int?) {
	Box(
		modifier = Modifier
			.fillMaxSize()
			.clip(LocalCardEnvironment.current.coverShape)
			.background(JellyfinTheme.colorScheme.button),
	) {
		if (image != null) Image(
			painter = painterResource(image),
			contentDescription = null,
			contentScale = ContentScale.Crop,
			modifier = Modifier.fillMaxSize(),
		)
		BasicText(
			text = text,
			style = JellyfinTheme.typography.default.merge(
				TextStyle(color = JellyfinTheme.colorScheme.onButton, fontSize = 12.sp, lineHeight = 15.sp)
			),
			maxLines = 2,
			overflow = TextOverflow.Ellipsis,
			modifier = Modifier
				.align(if (image != null) Alignment.BottomStart else Alignment.CenterStart)
				.padding(horizontal = 12.dp, vertical = if (image != null) 10.dp else 0.dp),
		)
	}
}

/** The title on a focused grid card; reports its height so the progress bar is drawn above it. */
@Composable
private fun CardOverlayTitle(
	title: String,
	focused: MutableState<Boolean>,
	height: MutableFloatState,
	modifier: Modifier,
) {
	// The height stays from the last time; the card only uses it while focused
	if (!focused.value) return
	Box(
		modifier = modifier
			.fillMaxWidth()
			.onSizeChanged { height.floatValue = it.height.toFloat() }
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

/** Title and subtitle below the card: space always reserved, text mostly only composed while the card is focused. */
@Composable
private fun CardPreviewText(model: CardModel, focused: MutableState<Boolean>) {
	val lines = LocalCardEnvironment.current.lineHeights
	val height = Space * 2 + Space +
		(if (model.title != null) lines.title else 0.dp) +
		(if (model.subtitle != null) lines.subtitle + (if (model.title != null) Space else 0.dp) else 0.dp)

	// Circles stand further apart: their names may go a little beyond them
	val side = if (model.round) 0.dp else Space
	val width = if (model.round) Modifier.requiredWidth(model.widthDp.dp + RoundTextExtra) else Modifier.fillMaxWidth()
	Box(modifier = width.height(height)) {
		val runs = focused.value
		if (runs || model.previewAlways) {
			Column(
				modifier = Modifier.padding(start = side, end = side, top = Space * 2, bottom = Space),
				verticalArrangement = Arrangement.spacedBy(Space),
			) {
				model.title?.let { if (runs) PreviewLine(it, TitleStyle) else StillLine(it, TitleStyle) }
				model.subtitle?.let { if (runs) PreviewLine(it, SubtitleStyle) else StillLine(it, SubtitleStyle) }
			}
		}
	}
}

/** Height in dp of a title below a card: one line with some space above and below. */
fun titleBelowDp(fontScale: Float): Int = ceil(TITLE_LINE_DP * fontScale).toInt() + TITLE_SPACE_DP

/** The title that always stands below a grid card; it only runs while the card is focused. */
@Composable
private fun CardTitleBelow(model: CardModel, focused: MutableState<Boolean>) {
	Box(modifier = Modifier.fillMaxWidth().height(model.titleHeight.dp).padding(top = Space)) {
		val title = model.title ?: return@Box
		if (focused.value) PreviewLine(title, TitleStyle) else StillLine(title, TitleStyle)
	}
}

@Composable
private fun StillLine(text: String, style: TextStyle) = BasicText(
	text = text,
	style = JellyfinTheme.typography.default.merge(style),
	maxLines = 1,
	overflow = TextOverflow.Ellipsis,
	modifier = Modifier.fillMaxWidth(),
)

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
