package org.jellyfin.androidtv.ui.background

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.motion.transitionsEnabled
import org.koin.compose.koinInject

/** How much of the backdrop is covered so text stays readable on it. */
private const val FILTER_ALPHA = 0xA0 / 255f

/** Details page: its own scrim darkens the side with the text, the picture itself stays brighter. */
private const val VIVID_FILTER_ALPHA = 0x40 / 255f

@Composable
fun AppBackground() {
	val backgroundService = koinInject<BackgroundService>()
	val currentBackground by backgroundService.currentBackground.collectAsState()
	val enabled by backgroundService.enabled.collectAsState()
	val vivid by backgroundService.vivid.collectAsState()

	val soft = transitionsEnabled()

	if (enabled) {
		AnimatedContent(
			targetState = currentBackground,
			transitionSpec = {
				val duration = (BackgroundService.TRANSITION_DURATION.inWholeMilliseconds / 2).toInt()
				if (!soft) EnterTransition.None togetherWith ExitTransition.None
				else fadeIn(tween(durationMillis = duration)) togetherWith fadeOut(snap(delayMillis = duration))
			},
			label = "BackgroundTransition",
		) { background ->
			if (background != null) {
				Image(
					bitmap = background,
					contentDescription = null,
					alignment = Alignment.Center,
					contentScale = ContentScale.Crop,
					colorFilter = ColorFilter.tint(
						EphyroColors.Background.copy(alpha = if (vivid) VIVID_FILTER_ALPHA else FILTER_ALPHA),
						BlendMode.SrcAtop,
					),
					// Blurred backdrops arrive already blurred from the BackgroundService
					modifier = Modifier
						.fillMaxSize()
				)
			} else {
				Box(Modifier.fillMaxSize().background(EphyroColors.Background))
			}
		}
	}
}
