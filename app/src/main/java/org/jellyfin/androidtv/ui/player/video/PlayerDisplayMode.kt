package org.jellyfin.androidtv.ui.player.video

import android.app.Activity
import android.view.Display
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import org.jellyfin.androidtv.preference.constant.RefreshRateSwitchingBehavior
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStreamType
import timber.log.Timber
import kotlin.math.abs

/** What the TV can be switched to. */
data class PlayerDisplayMode(val id: Int, val width: Int, val height: Int, val refreshRate: Float)

private const val MIN_WIDTH = 1280
private const val MIN_HEIGHT = 720

/** 23.976 is not 24: they are 0.001 apart, and the TV rounds a little too. */
private const val RATE_TOLERANCE = 0.0011

/** Hundredths of a Hz above the frame rate weigh like pixels beyond the size of the video. */
private const val RATE_WEIGHT = 100

/**
 * The mode that shows each picture of a video for the same time: its frame rate, two times or two and a half times that. Among those
 * the lowest rate, then the size closest to the video, with [keepSize] first the size of [native]. Null when none fits.
 */
@Suppress("LongParameterList")
fun bestDisplayMode(
	modes: List<PlayerDisplayMode>,
	native: PlayerDisplayMode,
	width: Int,
	height: Int,
	frameRate: Float,
	keepSize: Boolean,
): PlayerDisplayMode? {
	if (!frameRate.isFinite() || frameRate <= 0) return null
	val rates = listOf(frameRate.toDouble(), frameRate * 2.0, frameRate * 2.5)
	return modes
		.filter { it.width >= maxOf(width, MIN_WIDTH) && it.height >= maxOf(height, MIN_HEIGHT) }
		.mapNotNull { mode ->
			val rate = rates.firstOrNull { abs(mode.refreshRate - it) <= it * RATE_TOLERANCE } ?: return@mapNotNull null
			val sizeDifference = if (keepSize && mode.width == native.width && mode.height == native.height) -1 else mode.width - width
			Triple(mode, (rate - frameRate) * RATE_WEIGHT + sizeDifference, abs(mode.refreshRate - rate))
		}
		.minWithOrNull(compareBy({ it.second }, { it.third }))
		?.first
}

private fun Display.Mode.toPlayerMode() = PlayerDisplayMode(modeId, physicalWidth, physicalHeight, refreshRate)

private fun Activity.preferMode(id: Int) {
	val attributes = window.attributes
	if (attributes.preferredDisplayModeId == id) return
	attributes.preferredDisplayModeId = id
	window.attributes = attributes
}

/** The newest player. While one takes the place of another both are there for a moment. */
private var modeOwner: Any? = null

/** Switches the TV to the frame rate of the video in [source], and back when the player closes. */
@Composable
fun MatchFrameRate(source: MediaSourceInfo?, live: Boolean, behavior: RefreshRateSwitchingBehavior) {
	if (behavior == RefreshRateSwitchingBehavior.DISABLED) return
	val activity = LocalActivity.current ?: return
	@Suppress("DEPRECATION")
	val display = remember(activity) { activity.windowManager.defaultDisplay }
	// Before anything was switched
	val native = remember(display) { display.mode.toPlayerMode() }

	val me = remember { Any() }

	LaunchedEffect(source?.id, live) {
		// Nothing known about the pictures of a channel
		if (live) activity.preferMode(0)
		val video = source?.mediaStreams?.firstOrNull { it.type == MediaStreamType.VIDEO } ?: return@LaunchedEffect
		val best = bestDisplayMode(
			modes = display.supportedModes.map { it.toPlayerMode() },
			native = native,
			width = video.width ?: return@LaunchedEffect,
			height = video.height ?: return@LaunchedEffect,
			frameRate = video.realFrameRate ?: return@LaunchedEffect,
			keepSize = behavior == RefreshRateSwitchingBehavior.SCALE_ON_DEVICE,
		)
		Timber.i("Display mode for ${video.width}x${video.height}@${video.realFrameRate}: $best")
		// Without a fitting one that of the video before must not stay
		activity.preferMode(best?.id ?: 0)
	}
	DisposableEffect(activity) {
		modeOwner = me
		// Another player may have taken over by now, and switched for its own video
		onDispose { if (modeOwner === me) activity.preferMode(0) }
	}
}
