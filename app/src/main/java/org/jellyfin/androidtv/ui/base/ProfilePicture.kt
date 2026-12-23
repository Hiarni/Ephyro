package org.jellyfin.androidtv.ui.base

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.request.allowConversionToBitmap
import coil3.request.transformations
import kotlin.math.min
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.util.coil.SmoothSquareTransformation

/** Large enough to average from, small enough for a TV with little memory. */
private const val DECODE_SIZE = 1024

@Composable
fun ProfilePicture(
	url: String?,
	modifier: Modifier = Modifier,
	contentDescription: String? = null,
	iconPadding: PaddingValues = PaddingValues.Zero,
) {
	// The server sends the picture as uploaded: averaged down to the size it is shown in, see SmoothSquareTransformation
	var side by remember { mutableIntStateOf(0) }
	val context = LocalContext.current
	Box(
		modifier = modifier.onSizeChanged { side = min(it.width, it.height) }
	) {
		val userImagePainter = rememberAsyncImagePainter(
			model = remember(context, url, side) {
				ImageRequest.Builder(context)
					// Nothing to load before the size is known
					.data(url.takeIf { side > 0 })
					.size(DECODE_SIZE)
					.transformations(SmoothSquareTransformation(side))
					// Animated pictures keep moving, the transformation leaves them alone
					.allowConversionToBitmap(false)
					.build()
			},
			contentScale = ContentScale.Crop,
			filterQuality = FilterQuality.High,
		)
		val userImageState by userImagePainter.state.collectAsState()
		val userImageVisible = userImageState is AsyncImagePainter.State.Success

		if (!userImageVisible) {
			Icon(
				imageVector = ImageVector.vectorResource(R.drawable.ic_user),
				contentDescription = contentDescription,
				modifier = Modifier
					.align(Alignment.Center)
					.padding(iconPadding)
					.fillMaxSize()
			)
		} else {
			Image(
				painter = userImagePainter,
				contentDescription = contentDescription,
				contentScale = ContentScale.Crop,
				modifier = Modifier
					.aspectRatio(1f)
			)
		}
	}
}
