package org.jellyfin.androidtv.util.perf

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import java.io.PrintWriter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Records every frame of the current window and every selection step while started, to measure scrolling on a real TV
 * in the release build. Only adb can start it (through `dumpsys`, which needs the shell's DUMP permission), and it does
 * nothing until started:
 *
 *   adb shell dumpsys activity dev.hiarni.ephyro/org.jellyfin.androidtv.ui.browsing.MainActivity ephyro-frames start
 *   (hold a key, scroll …)
 *   adb shell dumpsys activity dev.hiarni.ephyro/org.jellyfin.androidtv.ui.browsing.MainActivity ephyro-frames stop
 *
 * `stop` prints one CSV line per frame (`F,…` in nanoseconds, columns in the header) and one per selection step
 * (`S,<System.nanoTime>`); frame timestamps use the same clock.
 */
object FrameRecorder {
	private const val MAX_FRAMES = 20_000
	private const val MAX_STEPS = 10_000
	private val COLUMNS = listOf(
		"intended", "vsync", "unknown", "input", "anim", "layout", "draw", "sync", "cmd", "swap", "total", "gpu", "first",
	)

	private val handler by lazy { Handler(HandlerThread("FrameRecorder").apply { start() }.looper) }

	// Written by the frame listener on the handler thread, read on the main thread after the listener is removed
	private var frames: LongArray? = null
	private var frameCount = 0

	// Main thread only
	private var steps: LongArray? = null
	private var stepCount = 0
	private var window: Window? = null
	private var listener: Window.OnFrameMetricsAvailableListener? = null

	/** Called on the main thread whenever the selection moves to another item. Free while not recording. */
	fun markStep() {
		val steps = steps ?: return
		if (stepCount < steps.size) steps[stepCount++] = System.nanoTime()
	}

	/** Handles `dumpsys activity <activity> ephyro-frames <start|stop>`; runs on the main thread. */
	fun command(activity: Activity, command: String?, writer: PrintWriter) {
		when (command) {
			"start" -> {
				stop()
				start(activity.window)
				writer.println("recording")
			}

			"stop" -> {
				stop()
				print(writer)
			}

			else -> writer.println("usage: ephyro-frames start|stop")
		}
	}

	private fun start(window: Window) {
		val data = LongArray(MAX_FRAMES * COLUMNS.size)
		frames = data
		frameCount = 0
		steps = LongArray(MAX_STEPS)
		stepCount = 0

		val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
			if (frameCount >= MAX_FRAMES) return@OnFrameMetricsAvailableListener
			val base = frameCount * COLUMNS.size
			data[base] = metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP)
			data[base + 1] = metrics.getMetric(FrameMetrics.VSYNC_TIMESTAMP)
			data[base + 2] = metrics.getMetric(FrameMetrics.UNKNOWN_DELAY_DURATION)
			data[base + 3] = metrics.getMetric(FrameMetrics.INPUT_HANDLING_DURATION)
			data[base + 4] = metrics.getMetric(FrameMetrics.ANIMATION_DURATION)
			data[base + 5] = metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION)
			data[base + 6] = metrics.getMetric(FrameMetrics.DRAW_DURATION)
			data[base + 7] = metrics.getMetric(FrameMetrics.SYNC_DURATION)
			data[base + 8] = metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION)
			data[base + 9] = metrics.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION)
			data[base + 10] = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
			data[base + 11] =
				if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) metrics.getMetric(FrameMetrics.GPU_DURATION) else -1
			data[base + 12] = metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME)
			frameCount++
		}
		window.addOnFrameMetricsAvailableListener(listener, handler)
		this.window = window
		this.listener = listener
	}

	private fun stop() {
		val window = window ?: return
		listener?.let { runCatching { window.removeOnFrameMetricsAvailableListener(it) } }
		this.window = null
		listener = null

		// Let a frame that is being written finish before the main thread reads the array
		val latch = CountDownLatch(1)
		handler.post { latch.countDown() }
		latch.await(1, TimeUnit.SECONDS)
	}

	private fun print(writer: PrintWriter) {
		val data = frames
		val steps = steps
		frames = null
		this.steps = null
		if (data == null || steps == null) {
			writer.println("not recording")
			return
		}

		writer.println("# api=${Build.VERSION.SDK_INT} frames=$frameCount steps=$stepCount")
		writer.println("F," + COLUMNS.joinToString(","))
		for (frame in 0 until frameCount) {
			val base = frame * COLUMNS.size
			writer.print("F")
			for (column in COLUMNS.indices) {
				writer.print(',')
				writer.print(data[base + column])
			}
			writer.println()
		}
		for (step in 0 until stepCount) writer.println("S,${steps[step]}")
	}
}
