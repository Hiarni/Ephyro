package org.jellyfin.androidtv.integration.dream.composable

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.ui.base.clock.Clock
import org.jellyfin.androidtv.ui.base.clock.ClockPlace
import org.jellyfin.androidtv.ui.base.clock.ClockSettings
import org.jellyfin.androidtv.ui.composable.modifier.overscan
import org.koin.compose.koinInject

@Composable
fun DreamHeader(
	showClock: Boolean,
) = Box(
	modifier = Modifier
		.fillMaxWidth()
		.overscan(),
) {
	// Clock
	AnimatedVisibility(
		visible = showClock,
		enter = fadeIn(),
		exit = fadeOut(),
		modifier = Modifier
			.align(Alignment.TopEnd)
			.burnInDrift(x = (-220).dp, y = 80.dp),
	) {
		val look by koinInject<ClockSettings>().look(ClockPlace.SCREENSAVER)
		Clock(look)
	}
}
