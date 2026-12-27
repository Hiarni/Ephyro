package org.jellyfin.androidtv.ui.composable

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.paint
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import coil3.ImageLoader
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.compose.rememberConstraintsSizeResolver
import coil3.network.HttpException
import coil3.request.ImageRequest
import coil3.request.crossfade
import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.blurHashPixelSize
import org.jellyfin.androidtv.ui.decodeBlurHash
import org.jellyfin.androidtv.ui.isLowRamDevice
import org.koin.compose.koinInject
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

private const val CROSSFADE_MS = 100

// ImageView only adjusts a side when the aspect ratios differ by more than this
private const val ASPECT_TOLERANCE = 0.0000001f

/**
 * An image from the server, drawn by Compose itself: the replacement for the AsyncImageView that used to be embedded as
 * an Android view. Shows the BlurHash while loading and fades the image in for 100 ms, both off in light mode, and no
 * BlurHash on devices with little memory. [placeholder] shows without an address, while loading without a BlurHash, and
 * when loading fails. The decoded bitmap fits the space the layout gives the image, never larger than the original.
 *
 * Sizes itself like the image view did (adjustViewBounds): a side the layout leaves open follows the image's aspect
 * ratio, and an image smaller than the space keeps its own size. Clip or round it with modifiers, as before.
 */
@Composable
fun RemoteImage(
	url: String?,
	modifier: Modifier = Modifier,
	blurHash: String? = null,
	placeholder: Painter? = null,
	/** Aspect ratio of the image, only used to decode the BlurHash in the right shape. */
	aspectRatio: Float = 1f,
	contentScale: ContentScale = ContentScale.Fit,
) {
	val context = LocalContext.current
	val imageLoader = koinInject<ImageLoader>()
	val userPreferences = koinInject<UserPreferences>()
	val sizeResolver = rememberConstraintsSizeResolver()

	// Prepared again only for another image, as the image view only loaded again then
	val load = remember(url, blurHash, aspectRatio) {
		val lightMode = userPreferences[UserPreferences.lightModeEnabled]
		val blurHashPainter = blurHash
			?.takeIf { showsBlurHash(url, lightMode, isLowRamDevice(context)) }
			?.let { hash -> blurHashPixelSize(aspectRatio)?.let { size -> decodeBlurHash(hash, size.width, size.height) } }
			?.let { BitmapPainter(it.asImageBitmap()) }

		RemoteImageLoad(
			request = ImageRequest.Builder(context)
				.data(url)
				.size(sizeResolver)
				.crossfade(crossfadeMillis(lightMode || !userPreferences[UserPreferences.transitionsEnabled]))
				.build(),
			blurHash = blurHashPainter,
		)
	}

	// Scale and precision come from the painter: decoded to fit the space, never scaled up beyond the original
	val painter = rememberAsyncImagePainter(
		model = load.request,
		imageLoader = imageLoader,
		placeholder = load.blurHash ?: placeholder,
		error = placeholder,
		fallback = placeholder,
		contentScale = contentScale,
	)

	// The server was out of reach: asks again while the image is on the screen, later each time
	LaunchedEffect(painter, load) {
		var retries = 0
		painter.state.collectLatest { state ->
			if (state !is AsyncImagePainter.State.Error || !isWorthRetrying(state.result.throwable)) return@collectLatest
			delay(IMAGE_RETRY_DELAYS_MS.getOrNull(retries++) ?: return@collectLatest)
			painter.restart()
		}
	}

	Box(
		modifier = modifier
			.then(sizeResolver)
			.then(AdjustViewBoundsElement(painter))
			.clipToBounds()
			.paint(painter, sizeToIntrinsics = false, alignment = Alignment.Center, contentScale = contentScale),
	)
}

/** How long an image waits before it is asked for again after a failure. */
internal val IMAGE_RETRY_DELAYS_MS = listOf(5_000L, 15_000L, 60_000L)

/** Whether an image that failed can come later: not when the server answered that it has none. */
internal fun isWorthRetrying(error: Throwable): Boolean =
	(error as? HttpException)?.response?.code?.let { it !in 400..499 } ?: (error is IOException || error is HttpException)

/**
 * A BlurHash on its own as a painter, decoded through the cache shared by all images. Null for a missing or broken hash,
 * so the caller draws nothing instead of crashing.
 */
@Composable
fun rememberBlurHashPainter(blurHash: String?, size: IntSize): Painter? = remember(blurHash, size) {
	blurHash?.let { decodeBlurHash(it, size.width, size.height) }?.let { BitmapPainter(it.asImageBitmap()) }
}

private class RemoteImageLoad(
	val request: ImageRequest,
	val blurHash: Painter?,
)

/** Whether an image shows its BlurHash while it loads: only when something loads, and not in light mode or with little memory. */
internal fun showsBlurHash(url: String?, lightMode: Boolean, lowRamDevice: Boolean) =
	url != null && !lightMode && !lowRamDevice

/** How long a loaded image fades in, 0 [atOnce] (light mode, no transitions). */
internal fun crossfadeMillis(atOnce: Boolean) = if (atOnce) 0 else CROSSFADE_MS

/**
 * Size of an image that adjusts its bounds to its content, measured exactly as an ImageView with adjustViewBounds inside
 * an AndroidView: fixed sides stay, open sides follow the aspect ratio of [image] (null or unspecified for none yet), and
 * an image that fits keeps its own size. The result always satisfies [constraints].
 */
internal fun adjustViewBoundsSize(constraints: Constraints, image: Size?): IntSize {
	val width = MeasureSide(constraints.minWidth, constraints.maxWidth)
	val height = MeasureSide(constraints.minHeight, constraints.maxHeight)

	// Without an image the view keeps its minimum size
	if (image == null || !image.isSpecified || !image.width.isFinite() || !image.height.isFinite()) {
		return IntSize(constraints.minWidth, constraints.minHeight)
	}
	val imageWidth = image.width.roundToInt().coerceAtLeast(1)
	val imageHeight = image.height.roundToInt().coerceAtLeast(1)

	val resizeWidth = !width.exact
	val resizeHeight = !height.exact
	if (!resizeWidth && !resizeHeight) return IntSize(width.size, height.size)

	val desiredAspect = imageWidth.toFloat() / imageHeight
	var widthSize = width.resolveAdjusted(imageWidth)
	var heightSize = height.resolveAdjusted(imageHeight)
	val actualAspect = widthSize.toFloat() / heightSize
	if (abs(actualAspect - desiredAspect) > ASPECT_TOLERANCE) {
		var done = false
		if (resizeWidth) {
			val newWidth = (desiredAspect * heightSize).toInt()
			if (!resizeHeight) widthSize = width.resolveAdjusted(newWidth)
			if (newWidth <= widthSize) {
				widthSize = newWidth
				done = true
			}
		}
		if (!done && resizeHeight) {
			val newHeight = (widthSize / desiredAspect).toInt()
			if (!resizeWidth) heightSize = height.resolveAdjusted(newHeight)
			if (newHeight <= heightSize) heightSize = newHeight
		}
	}

	return IntSize(
		widthSize.coerceIn(constraints.minWidth, constraints.maxWidth),
		heightSize.coerceIn(constraints.minHeight, constraints.maxHeight),
	)
}

/** One side of the constraints as the measure spec AndroidView gave the image view: exact, at most, or unspecified. */
private class MeasureSide(min: Int, max: Int) {
	val exact = min == max
	private val bounded = max != Constraints.Infinity
	val size = if (exact || bounded) max else 0

	fun resolveAdjusted(desired: Int) = when {
		exact -> size
		bounded -> min(desired, size)
		else -> desired
	}
}

private data class AdjustViewBoundsElement(val painter: Painter) : ModifierNodeElement<AdjustViewBoundsNode>() {
	override fun create() = AdjustViewBoundsNode(painter)
	override fun update(node: AdjustViewBoundsNode) {
		node.painter = painter
	}

	override fun InspectorInfo.inspectableProperties() {
		name = "adjustViewBounds"
	}
}

private class AdjustViewBoundsNode(var painter: Painter) : Modifier.Node(), LayoutModifierNode {
	override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
		// Reading the size here measures again when the painter switches from placeholder to image
		val size = adjustViewBoundsSize(constraints, painter.intrinsicSize)
		val placeable = measurable.measure(Constraints.fixed(size.width, size.height))
		return layout(size.width, size.height) { placeable.place(0, 0) }
	}
}
