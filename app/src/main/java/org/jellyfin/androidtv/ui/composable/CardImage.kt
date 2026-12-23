package org.jellyfin.androidtv.ui.composable

import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import coil3.ImageLoader
import coil3.asImage
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.request.transformations
import coil3.transform.RoundedCornersTransformation
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.decodeBlurHash
import org.jellyfin.androidtv.ui.isLowRamDevice
import org.koin.compose.koinInject
import kotlin.math.round

private const val CROSSFADE_MS = 100
private const val BLURHASH_RESOLUTION = 32

/**
 * The image of a card, drawn by Compose itself. Cards sit in scrolling grids and rows: an embedded Android image view
 * would have to be positioned again in every card on every frame while the grid moves, which makes scrolling stutter on
 * weak TV devices. Shows the BlurHash while loading and fades the image in, both off in light mode.
 *
 * The rounded corners of [shape] are cut into the loaded image once, a rounded clip on every frame costs those devices
 * noticeable GPU time. Only the BlurHash placeholder is clipped while the image loads.
 */
@Composable
fun CardImage(
	url: String,
	blurHash: String?,
	aspectRatio: Float,
	scaleType: ImageView.ScaleType,
	shape: CornerBasedShape,
	modifier: Modifier = Modifier,
) {
	val context = LocalContext.current
	val density = LocalDensity.current
	val cornerRadius = remember(shape, density) { shape.topStart.toPx(Size(1f, 1f), density) }
	val imageLoader = koinInject<ImageLoader>()
	val userPreferences = koinInject<UserPreferences>()
	val lightMode = remember { userPreferences[UserPreferences.lightModeEnabled] }

	val request = remember(url, blurHash, aspectRatio, lightMode, cornerRadius) {
		val blurHashImage = if (blurHash != null && !lightMode && aspectRatio > 0 && !isLowRamDevice(context)) {
			val width = if (aspectRatio > 1) round(BLURHASH_RESOLUTION * aspectRatio).toInt() else BLURHASH_RESOLUTION
			val height = if (aspectRatio >= 1) BLURHASH_RESOLUTION else round(BLURHASH_RESOLUTION / aspectRatio).toInt()
			decodeBlurHash(blurHash, width, height)?.asImage()
		} else null

		ImageRequest.Builder(context)
			.data(url)
			.placeholder(blurHashImage)
			.apply { if (cornerRadius > 0f) transformations(RoundedCornersTransformation(cornerRadius)) }
			.apply { if (lightMode || !userPreferences[UserPreferences.transitionsEnabled]) crossfade(false) else crossfade(CROSSFADE_MS) }
			.build()
	}

	val contentScale = when (scaleType) {
		ImageView.ScaleType.CENTER_CROP -> ContentScale.Crop
		ImageView.ScaleType.FIT_XY -> ContentScale.FillBounds
		ImageView.ScaleType.CENTER_INSIDE -> ContentScale.Inside
		ImageView.ScaleType.CENTER -> ContentScale.None
		else -> ContentScale.Fit
	}
	val painter = rememberAsyncImagePainter(model = request, imageLoader = imageLoader, contentScale = contentScale)
	val state by painter.state.collectAsState()

	Image(
		painter = painter,
		contentDescription = null,
		contentScale = contentScale,
		modifier = modifier.then(if (state is AsyncImagePainter.State.Success) Modifier else Modifier.clip(shape)),
	)
}
