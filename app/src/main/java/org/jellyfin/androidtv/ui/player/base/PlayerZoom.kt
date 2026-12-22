package org.jellyfin.androidtv.ui.player.base

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.ZoomMode
import org.koin.compose.koinInject
import kotlin.math.abs

/** A difference this small fills the screen instead of leaving hairline bars (AspectRatioFrameLayout does the same). */
private const val MAX_RATIO_DEFORMATION = 0.01f

/**
 * Size of the picture in [container] for a video with [aspectRatio] (0 while unknown). Gives the results of the legacy player, whose
 * VideoManager.setZoom picks a resize mode of Media3's AspectRatioFrameLayout:
 *
 * - [ZoomMode.FIT] (RESIZE_MODE_FIT): all of the picture, with bars,
 * - [ZoomMode.AUTO_CROP] (RESIZE_MODE_ZOOM): no bars, the picture is larger than the container on one side and cut off there,
 * - [ZoomMode.STRETCH] (RESIZE_MODE_FILL): the container, the picture is distorted.
 */
fun videoPictureSize(container: IntSize, aspectRatio: Float, zoomMode: ZoomMode): IntSize {
	if (aspectRatio <= 0f || container.width <= 0 || container.height <= 0) return container

	val containerRatio = container.width.toFloat() / container.height
	val deformation = aspectRatio / containerRatio - 1f
	if (abs(deformation) <= MAX_RATIO_DEFORMATION) return container

	val fullWidth = IntSize(container.width, (container.width / aspectRatio).toInt())
	val fullHeight = IntSize((container.height * aspectRatio).toInt(), container.height)
	val wider = deformation > 0f

	return when (zoomMode) {
		ZoomMode.FIT -> if (wider) fullWidth else fullHeight
		ZoomMode.AUTO_CROP -> if (wider) fullHeight else fullWidth
		ZoomMode.STRETCH -> container
	}
}

/**
 * Fill the space with the picture of a video: takes all of it and centers the content at its [videoPictureSize], which may reach
 * beyond the edges.
 */
fun Modifier.videoPicture(aspectRatio: Float, zoomMode: ZoomMode): Modifier = layout { measurable, constraints ->
	val container = IntSize(constraints.maxWidth, constraints.maxHeight)
	val picture = videoPictureSize(container, aspectRatio, zoomMode)
	val placeable = measurable.measure(Constraints.fixed(picture.width, picture.height))

	layout(container.width, container.height) {
		placeable.place((container.width - picture.width) / 2, (container.height - picture.height) / 2)
	}
}

/**
 * The zoom mode of the open player. It starts with the preference and, like in the legacy player, a change while watching lasts until
 * the player closes and does not touch the preference.
 */
@Stable
class PlayerZoomState(initialMode: ZoomMode) {
	var mode by mutableStateOf(initialMode)
}

@Composable
fun rememberPlayerZoomState(
	userPreferences: UserPreferences = koinInject(),
): PlayerZoomState = remember { PlayerZoomState(userPreferences[UserPreferences.playerZoomMode]) }
