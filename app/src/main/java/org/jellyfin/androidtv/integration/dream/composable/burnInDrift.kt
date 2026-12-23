package org.jellyfin.androidtv.integration.dream.composable

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import kotlin.math.abs
import kotlin.random.Random

/** Time for one way across the range, and the other one: not multiples, so the path covers the whole range. */
private const val DRIFT_X_MS = 47_000L
private const val DRIFT_Y_MS = 29_000L

/**
 * Protects the screen against burn-in: the content wanders calmly, but fast enough to be seen, within the range between its place and its place moved
 * by [x] and [y] (negative to the left and up), starting somewhere else in it every time. Driven by the frame time, so it
 * also moves when animations are turned off in the system settings.
 */
fun Modifier.burnInDrift(x: Dp, y: Dp): Modifier = composed {
	val startX = remember { Random.nextFloat() * 2f }
	val startY = remember { Random.nextFloat() * 2f }
	val elapsed = remember { mutableLongStateOf(0L) }
	LaunchedEffect(Unit) {
		val begin = withFrameMillis { it }
		while (true) withFrameMillis { elapsed.longValue = it - begin }
	}

	graphicsLayer {
		translationX = x.toPx() * driftPosition(elapsed.longValue, DRIFT_X_MS, startX)
		translationY = y.toPx() * driftPosition(elapsed.longValue, DRIFT_Y_MS, startY)
	}
}

/** The place in the range (0..1) after [elapsed]: to and fro at a steady pace, [oneWay] each, from [start] (0..2) on. */
internal fun driftPosition(elapsed: Long, oneWay: Long, start: Float): Float {
	val period = 2 * oneWay
	val way = ((elapsed % period).toFloat() / oneWay + start) % 2f
	return 1f - abs(1f - way)
}
