package org.jellyfin.androidtv.ui.tv.card

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.paint
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.request.transformations
import coil3.transform.RoundedCornersTransformation
import org.jellyfin.androidtv.ui.cachedBlurHash
import org.koin.compose.koinInject

private const val CROSSFADE_MS = 100

/**
 * The cover of a [TvCard], drawn by Compose (no embedded Android view). The rounded corners are cut into the loaded
 * bitmap once by Coil, so the finished card needs no clip on every frame. While loading, the BlurHash placeholder
 * (decoded off the main thread by [CardModelFactory]) is drawn clipped to the cover shape. Nothing here reads state
 * while composing: the switch from placeholder to image happens in the draw phase.
 */
@Composable
internal fun CardCover(
	url: String,
	blurHash: String?,
	aspectRatio: Float,
	fit: Boolean,
	shape: CornerBasedShape,
	modifier: Modifier = Modifier,
) {
	val context = LocalContext.current
	val density = LocalDensity.current
	val environment = LocalCardEnvironment.current
	val imageLoader = environment.imageLoader ?: koinInject()
	val lightMode = environment.lightMode
	val cornerRadius = remember(shape, density) { shape.topStart.toPx(Size(1f, 1f), density) }
	val contentScale = if (fit) ContentScale.Fit else ContentScale.Crop

	val request = remember(url, cornerRadius, lightMode) {
		ImageRequest.Builder(context)
			.data(url)
			.apply { if (cornerRadius > 0f) transformations(RoundedCornersTransformation(cornerRadius)) }
			.apply { if (lightMode) crossfade(false) else crossfade(CROSSFADE_MS) }
			.build()
	}
	val painter = rememberAsyncImagePainter(model = request, imageLoader = imageLoader, contentScale = contentScale)
	val placeholder = remember(blurHash, aspectRatio) {
		if (blurHash == null) null
		else blurHashSize(aspectRatio).let { (w, h) -> cachedBlurHash(blurHash, w, h)?.asImageBitmap() }
	}

	Box(
		modifier = modifier
			.drawWithCache {
				val clip = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
				val target = IntSize(size.width.toInt(), size.height.toInt())
				onDrawBehind {
					if (placeholder != null && painter.state.value !is AsyncImagePainter.State.Success) {
						clipPath(clip) { drawImage(placeholder, dstOffset = IntOffset.Zero, dstSize = target) }
					}
				}
			}
			.paint(painter, sizeToIntrinsics = false, contentScale = contentScale),
	)
}
