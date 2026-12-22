package org.jellyfin.androidtv.ui.base.badge

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.constant.CardBadgeShape
import org.jellyfin.androidtv.ui.base.TypographyDefaults
import org.jellyfin.androidtv.ui.tv.card.CardRecording
import org.jellyfin.design.Tokens
import kotlin.math.max
import kotlin.math.roundToInt

private val Space = Tokens.Space.spaceXs
private val ProgressHeight = 4.dp
private val RecordIconSize = 24.dp
private val GlassEdge = 1.dp
private val CornerMargin = 2.dp
private const val WATCHED_ICON = 0.5f
private const val FAVORITE_ICON = 0.6f
private const val PILL_MIN_WIDTH = 1.4f
private const val PILL_PADDING = 0.7f
private const val SQUARE_PADDING = 0.45f
private const val SQUARE_CORNER = 0.22f
private const val GLASS_PADDING = 0.55f
private const val GLASS_CORNER = 0.32f
private const val MAX_BADGES = 2

/**
 * The bitmaps and measured numbers the badges are drawn with, for one screen density; shared by all cards (see
 * [cardBadgeArt]). Icons are white masks tinted while drawing, numbers are measured once per size. Main thread only.
 */
class CardBadgeArt internal constructor(context: Context, val density: Density) {
	private val context = context.applicationContext
	private val textMeasurer = TextMeasurer(createFontFamilyResolver(this.context), density, LayoutDirection.Ltr, 0)

	// Recently used numbers and icons, looked up without allocating
	private val numberCounts = IntArray(NUMBER_CACHE)
	private val numberSizes = IntArray(NUMBER_CACHE)
	private val numberLayouts = arrayOfNulls<TextLayoutResult>(NUMBER_CACHE)
	private var numberNext = 0
	private val iconRes = IntArray(ICON_CACHE)
	private val iconSizes = IntArray(ICON_CACHE)
	private val iconBitmaps = arrayOfNulls<ImageBitmap>(ICON_CACHE)
	private var iconNext = 0

	/** The measured [label] of [count] in [textSp] sp (a hundredth precise); count -1 stands for "9+". */
	internal fun number(count: Int, label: String, textSp: Float): TextLayoutResult {
		val size = (textSp * 100f).roundToInt()
		for (i in 0 until NUMBER_CACHE) {
			if (numberCounts[i] == count && numberSizes[i] == size) numberLayouts[i]?.let { return it }
		}
		val style = TypographyDefaults.Badge.copy(fontSize = (size / 100f).sp)
		val layout = textMeasurer.measure(label, style, density = density)
		val slot = numberNext
		numberNext = (numberNext + 1) % NUMBER_CACHE
		numberCounts[slot] = count
		numberSizes[slot] = size
		numberLayouts[slot] = layout
		return layout
	}

	/** The icon [res] as a white mask of [sizePx] px, or null if it can't be loaded. */
	internal fun icon(@DrawableRes res: Int, sizePx: Int): ImageBitmap? {
		val px = sizePx.coerceAtLeast(1)
		for (i in 0 until ICON_CACHE) {
			if (iconRes[i] == res && iconSizes[i] == px) iconBitmaps[i]?.let { return it }
		}
		val drawable = ContextCompat.getDrawable(context, res)?.mutate() ?: return null
		drawable.setTint(Color.White.toArgb())
		val bitmap = drawable.toBitmap(px, px).asImageBitmap()
		val slot = iconNext
		iconNext = (iconNext + 1) % ICON_CACHE
		iconRes[slot] = res
		iconSizes[slot] = px
		iconBitmaps[slot] = bitmap
		return bitmap
	}

	private companion object {
		const val NUMBER_CACHE = 32
		const val ICON_CACHE = 12
	}
}

private object CardBadgeArts {
	private var last: CardBadgeArt? = null

	fun get(context: Context, density: Density): CardBadgeArt {
		val art = last
		if (art != null && art.density.density == density.density && art.density.fontScale == density.fontScale) return art
		return CardBadgeArt(context, Density(density.density, density.fontScale)).also { last = it }
	}
}

/** The badge art of [density], shared by every card of the app. Main thread only. */
fun cardBadgeArt(context: Context, density: Density): CardBadgeArt = CardBadgeArts.get(context, density)

/** Colour filters of the signs, cached per colour: drawing a tinted icon allocates nothing. */
private object CardBadgeTints {
	private const val SIZE = 16
	private val colors = LongArray(SIZE)
	private val filters = arrayOfNulls<ColorFilter>(SIZE)
	private var next = 0

	fun get(color: Color): ColorFilter {
		val key = color.value.toLong()
		for (i in 0 until SIZE) {
			if (colors[i] == key) filters[i]?.let { return it }
		}
		val filter = ColorFilter.tint(color)
		colors[next] = key
		filters[next] = filter
		next = (next + 1) % SIZE
		return filter
	}
}

/** Corner triangles, cut to the rounded cover once per size. */
private object CardBadgeCorners {
	private const val SIZE = 8
	private val keys = Array(SIZE) { FloatArray(6) }
	private val paths = arrayOfNulls<Path>(SIZE)
	private var next = 0

	@Suppress("LongParameterList")
	fun get(width: Float, height: Float, radius: Float, leg: Float, lift: Float, top: Boolean, end: Boolean): Path {
		val corner = (if (top) 0f else 2f) + (if (end) 1f else 0f)
		for (i in 0 until SIZE) {
			val key = keys[i]
			val path = paths[i] ?: continue
			if (key[0] == width && key[1] == height && key[2] == radius && key[3] == leg && key[4] == lift && key[5] == corner) {
				return path
			}
		}
		// The corner point and the two ends of the legs along the edges
		val x = if (end) width else 0f
		val y = if (top) 0f else height - lift
		val dx = if (end) -leg else leg
		val dy = if (top) leg else -leg
		val triangle = Path().apply {
			moveTo(x, y)
			lineTo(x + dx, y)
			lineTo(x, y + dy)
			close()
		}
		// In a rounded corner the triangle follows the cover's edge; lifted above a title it has no corner to follow
		val path = if (radius > 0f && lift == 0f) {
			val cover = Path().apply { addRoundRect(RoundRect(0f, 0f, width, height, CornerRadius(radius))) }
			Path().apply { op(triangle, cover, PathOperation.Intersect) }
		} else triangle
		val key = keys[next]
		key[0] = width
		key[1] = height
		key[2] = radius
		key[3] = leg
		key[4] = lift
		key[5] = corner
		paths[next] = path
		next = (next + 1) % SIZE
		return path
	}
}

/** Working memory of [drawCardBadges], so drawing allocates nothing; main thread only. */
private object Scratch {
	val kinds = IntArray(MAX_BADGES)
	val widths = FloatArray(MAX_BADGES)
	val heights = FloatArray(MAX_BADGES)
	val places = FloatArray(MAX_BADGES * 2)
	val signs = arrayOfNulls<TextLayoutResult>(MAX_BADGES)
	val colors = LongArray(MAX_BADGES)
	private var stroke: Stroke? = null

	fun stroke(width: Float): Stroke = stroke?.takeIf { it.width == width } ?: Stroke(width).also { stroke = it }
}

private const val SIGN_WATCHED = 0
private const val SIGN_FAVORITE = 1
private const val SIGN_NUMBER = 2

/**
 * Draws the badges, the recording icon and the progress bar of a card over its cover of [coverSize] with [radius] px
 * corners at the origin, as [look] says. [progress] is the progress to show (saved or live, NaN for none);
 * [titleHeight] px at the bottom are taken by the title of a focused card, the bar and bottom badges stay above it.
 * Shared by every card of the app (Compose cards, leanback cards, the settings preview). Allocates nothing once the
 * numbers and icons of a size are cached; main thread only.
 */
@Suppress("LongParameterList", "LongMethod", "CyclomaticComplexMethod")
fun DrawScope.drawCardBadges(
	look: CardBadgeLook,
	art: CardBadgeArt,
	coverSize: Size,
	radius: Float,
	data: CardBadgeData,
	progress: Float,
	trackColor: Color,
	titleHeight: Float = 0f,
) {
	val width = coverSize.width
	val height = coverSize.height
	if (width <= 0f || height <= 0f) return
	val space = Space.toPx()
	val alpha = look.alpha
	val scale = cardBadgeScale(width / density, height / density)
	val badgeHeight = (look.size.heightDp * scale).dp.toPx()
	val textSp = look.size.textSp * scale
	val shape = look.shape
	val position = look.position

	// Which badges: the watched mark or the number first (in the corner), then the heart
	var count = 0
	val signs = Scratch.signs
	val colors = Scratch.colors
	val kinds = Scratch.kinds
	val watchedColor = look.watchedColor
	val countColor = look.countColor
	if (data.watched && watchedColor != null) {
		kinds[count] = SIGN_WATCHED
		colors[count] = watchedColor.value.toLong()
		signs[count] = null
		count++
	} else if (countColor != null) {
		val label = cardBadgeCountLabel(data.unplayedCount, look.countFrom, look.countCapped)
		if (label != null) {
			kinds[count] = SIGN_NUMBER
			colors[count] = countColor.value.toLong()
			signs[count] = art.number(if (label == CARD_BADGE_CAPPED_LABEL) -1 else data.unplayedCount, label, textSp)
			count++
		}
	}
	val favoriteColor = look.favoriteColor
	if (data.favorite && favoriteColor != null) {
		kinds[count] = SIGN_FAVORITE
		colors[count] = favoriteColor.value.toLong()
		signs[count] = null
		count++
	}

	// Progress bar, above the title of a focused card; next to a corner triangle at the bottom it ends before it
	val progressColor = look.progressColor
	val showProgress = !progress.isNaN() && progressColor != null
	val barHeight = ProgressHeight.toPx()
	val titleSpace = if (titleHeight > 0f) titleHeight + space else 0f
	val corner = shape == CardBadgeShape.CORNER && count > 0
	var leg = 0f
	if (corner) {
		val sign = signs[0]
		val icon = badgeHeight * signIconShare(kinds[0])
		val signWidth = if (sign != null) sign.size.width.toFloat() else icon
		val signHeight = if (sign != null) sign.size.height.toFloat() else icon
		leg = cardBadgeCornerLeg(badgeHeight, signWidth, signHeight, CornerMargin.toPx())
	}
	if (showProgress) {
		var left = space * 2
		var right = width - space * 2
		if (corner && !position.top) {
			if (position.end) right = minOf(right, width - leg) else left = max(left, leg)
		}
		val top = height - space * 2 - barHeight - titleSpace
		val barWidth = right - left
		if (barWidth > 0f) {
			val cornerRadius = CornerRadius(barHeight, barHeight)
			drawRoundRect(trackColor, Offset(left, top), Size(barWidth, barHeight), cornerRadius)
			if (progress > 0f) {
				drawRoundRect(progressColor, Offset(left, top), Size(barWidth * progress.coerceIn(0f, 1f), barHeight), cornerRadius)
			}
		}
	}

	// Recording, top left as in earlier versions; top right when the badges take the top left corner
	val recordColor = when (data.recording) {
		CardRecording.NONE -> null
		CardRecording.SINGLE -> Tokens.Color.colorGrey100
		CardRecording.SERIES -> Tokens.Color.colorRed600
	}
	if (recordColor != null) {
		val iconPx = RecordIconSize.roundToPx()
		art.icon(R.drawable.ic_record_series, iconPx)?.let { icon ->
			val badgesTopStart = count > 0 && position.top && !position.end
			val x = if (badgesTopStart) width - space - iconPx else space
			drawImage(icon, Offset(x, space), colorFilter = CardBadgeTints.get(recordColor))
		}
	}

	if (count == 0) return

	// Sizes, then places along the edge
	val widths = Scratch.widths
	val heights = Scratch.heights
	val first = if (corner) 1 else 0
	for (i in first until count) {
		val sign = signs[i]
		val textWidth = if (sign != null) sign.size.width.toFloat() else Float.NaN
		val badgeShape = if (corner) CardBadgeShape.CIRCLE else shape
		widths[i - first] = badgeWidth(badgeShape, badgeHeight, textWidth, space)
		heights[i - first] = badgeHeight
	}
	val bottomReserved = titleSpace + if (showProgress) space * 2 + barHeight else 0f
	val inset = cardBadgeInset(if (corner) CardBadgeShape.CIRCLE else shape, space, radius)
	val places = Scratch.places
	placeCardBadges(
		position = position,
		coverWidth = width,
		coverHeight = height,
		inset = inset,
		gap = space,
		bottomReserved = bottomReserved,
		lead = leg,
		leadLift = titleSpace,
		widths = widths,
		heights = heights,
		count = count - first,
		out = places,
	)

	if (corner) {
		val fill = Color(colors[0].toULong())
		val lift = if (position.top) 0f else titleSpace
		val path = CardBadgeCorners.get(width, height, radius, leg, lift, position.top, position.end)
		drawPath(path, fill, alpha = alpha)
		val offset = leg * CARD_BADGE_CORNER_SIGN
		val centerX = if (position.end) width - offset else offset
		val centerY = if (position.top) offset else height - lift - offset
		drawSign(art, kinds[0], signs[0], cardBadgeSignOnFill(fill), centerX, centerY, badgeHeight, alpha)
	}

	for (i in first until count) {
		val slot = i - first
		val left = places[slot * 2]
		val top = places[slot * 2 + 1]
		val badgeWidth = widths[slot]
		val color = Color(colors[i].toULong())
		val badgeShape = if (corner) CardBadgeShape.CIRCLE else shape
		val cornerRadius = CornerRadius(badgeCorner(badgeShape, badgeHeight))
		val sign = if (badgeShape == CardBadgeShape.GLASS) {
			drawRoundRect(CardBadgeGlassGround, Offset(left, top), Size(badgeWidth, badgeHeight), cornerRadius,
				alpha = alpha * CARD_BADGE_GLASS_GROUND_ALPHA)
			val edge = GlassEdge.toPx()
			drawRoundRect(
				color,
				Offset(left + edge / 2, top + edge / 2),
				Size(badgeWidth - edge, badgeHeight - edge),
				CornerRadius(max(0f, cornerRadius.x - edge / 2)),
				style = Scratch.stroke(edge),
				alpha = alpha * CARD_BADGE_GLASS_EDGE_ALPHA,
			)
			cardBadgeSignOnGlass(color)
		} else {
			drawRoundRect(color, Offset(left, top), Size(badgeWidth, badgeHeight), cornerRadius, alpha = alpha)
			cardBadgeSignOnFill(color)
		}
		drawSign(art, kinds[i], signs[i], sign, left + badgeWidth / 2, top + badgeHeight / 2, badgeHeight, alpha)
	}
}

private fun signIconShare(kind: Int) = if (kind == SIGN_FAVORITE) FAVORITE_ICON else WATCHED_ICON

/** Width of a badge of [shape] and [height] around a number of [textWidth] px, or around an icon (NaN). */
private fun badgeWidth(shape: CardBadgeShape, height: Float, textWidth: Float, space: Float): Float = when {
	shape == CardBadgeShape.PILL -> max(height * PILL_MIN_WIDTH, (if (textWidth.isNaN()) 0f else textWidth) + height * PILL_PADDING)
	textWidth.isNaN() -> height
	shape == CardBadgeShape.SQUARE -> max(height, textWidth + height * SQUARE_PADDING)
	shape == CardBadgeShape.GLASS -> max(height, textWidth + height * GLASS_PADDING)
	// The circle of earlier versions: a pill as soon as the number needs more room
	else -> max(height, textWidth + space * 2)
}

private fun badgeCorner(shape: CardBadgeShape, height: Float): Float = when (shape) {
	CardBadgeShape.SQUARE -> height * SQUARE_CORNER
	CardBadgeShape.GLASS -> height * GLASS_CORNER
	else -> height / 2
}

@Suppress("LongParameterList")
private fun DrawScope.drawSign(
	art: CardBadgeArt,
	kind: Int,
	number: TextLayoutResult?,
	color: Color,
	centerX: Float,
	centerY: Float,
	badgeHeight: Float,
	alpha: Float,
) {
	if (kind == SIGN_NUMBER && number != null) {
		drawText(
			number,
			color = color,
			topLeft = Offset(centerX - number.size.width / 2f, centerY - number.size.height / 2f),
			alpha = alpha,
		)
		return
	}
	val res = if (kind == SIGN_FAVORITE) R.drawable.ic_heart else R.drawable.ic_watch
	val size = (badgeHeight * signIconShare(kind)).roundToInt()
	val icon = art.icon(res, size) ?: return
	drawImage(
		icon,
		Offset((centerX - icon.width / 2f).roundToInt().toFloat(), (centerY - icon.height / 2f).roundToInt().toFloat()),
		alpha = alpha,
		colorFilter = CardBadgeTints.get(color),
	)
}

/** A number read while drawing, without boxing: progress (NaN for none) or a title's height. */
fun interface CardBadgeValue {
	fun value(): Float
}

/**
 * Draws the badges and progress bar of [data] above this element's content (the card's cover) as the shared [look]
 * says, in the form of [shape]. [progress] gives the progress to show (live or saved, NaN for none) and
 * [titleHeight] the height of a title at the bottom (0 without); both and [look] are read while drawing, so a change
 * only redraws this card. One draw node, for cards that are not [org.jellyfin.androidtv.ui.tv.card.TvCard]s.
 */
@Suppress("LongParameterList")
fun Modifier.cardBadges(
	shape: CornerBasedShape,
	look: State<CardBadgeLook>,
	art: CardBadgeArt,
	data: CardBadgeData,
	trackColor: Color,
	progress: CardBadgeValue,
	titleHeight: CardBadgeValue = NoTitle,
): Modifier = this then CardBadgesElement(shape, look, art, data, trackColor, progress, titleHeight)

private val NoTitle = CardBadgeValue { 0f }

private data class CardBadgesElement(
	val shape: CornerBasedShape,
	val look: State<CardBadgeLook>,
	val art: CardBadgeArt,
	val data: CardBadgeData,
	val trackColor: Color,
	val progress: CardBadgeValue,
	val titleHeight: CardBadgeValue,
) : ModifierNodeElement<CardBadgesNode>() {
	override fun create() = CardBadgesNode(this)

	override fun update(node: CardBadgesNode) {
		node.element = this
		node.invalidateDraw()
	}

	override fun InspectorInfo.inspectableProperties() {
		name = "cardBadges"
	}
}

private class CardBadgesNode(var element: CardBadgesElement) : Modifier.Node(), DrawModifierNode {
	override val shouldAutoInvalidate = false

	override fun ContentDrawScope.draw() {
		drawContent()
		val element = element
		drawCardBadges(
			look = element.look.value,
			art = element.art,
			coverSize = size,
			radius = element.shape.topStart.toPx(size, this),
			data = element.data,
			progress = element.progress.value(),
			trackColor = element.trackColor,
			titleHeight = element.titleHeight.value(),
		)
	}
}
