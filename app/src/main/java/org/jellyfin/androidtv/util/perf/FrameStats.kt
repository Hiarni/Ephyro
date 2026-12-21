package org.jellyfin.androidtv.util.perf

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import androidx.annotation.RequiresApi
import timber.log.Timber
import kotlin.math.roundToInt

// Frames slower than this count as jank (1.5 frames at 60 Hz)
private const val JANK_THRESHOLD_NS = 25_000_000L
private const val REPORT_INTERVAL_NS = 5_000_000_000L

/**
 * Debug builds only: logs every five seconds how many frames the current screen drew and how many came late,
 * e.g. "Frames HomeActivity: 58 fps, 2 of 290 late (1 %), slowest 41 ms". Filter logcat for "Frames".
 * Only time with drawing counts, so an idle screen reports nothing.
 */
fun installFrameStats(application: Application) {
	// Frame metrics exist since Android 7
	if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
	application.registerActivityLifecycleCallbacks(FrameStats())
}

@RequiresApi(Build.VERSION_CODES.N)
private class FrameStats : Application.ActivityLifecycleCallbacks {

	private val handler by lazy { Handler(HandlerThread("FrameStats").apply { start() }.looper) }
	private val listeners = mutableMapOf<Activity, Window.OnFrameMetricsAvailableListener>()

	override fun onActivityResumed(activity: Activity) {
		val name = activity.javaClass.simpleName
		var windowStart = 0L
		var frames = 0
		var late = 0
		var slowest = 0L

		val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
			val duration = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
			val start = metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP)
			if (windowStart == 0L) windowStart = start

			frames++
			if (duration > JANK_THRESHOLD_NS) late++
			if (duration > slowest) slowest = duration

			val elapsed = start - windowStart
			if (elapsed >= REPORT_INTERVAL_NS) {
				val fps = frames * 1_000_000_000.0 / elapsed
				Timber.i("Frames %s: %d fps, %d of %d late (%d %%), slowest %d ms", name, fps.roundToInt(), late, frames, late * 100 / frames, slowest / 1_000_000)
				windowStart = start
				frames = 0
				late = 0
				slowest = 0
			}
		}

		activity.window.addOnFrameMetricsAvailableListener(listener, handler)
		listeners[activity] = listener
	}

	override fun onActivityPaused(activity: Activity) {
		listeners.remove(activity)?.let { runCatching { activity.window.removeOnFrameMetricsAvailableListener(it) } }
	}

	override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
	override fun onActivityStarted(activity: Activity) = Unit
	override fun onActivityStopped(activity: Activity) = Unit
	override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
	override fun onActivityDestroyed(activity: Activity) = Unit
}
