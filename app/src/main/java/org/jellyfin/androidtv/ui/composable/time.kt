package org.jellyfin.androidtv.ui.composable

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Date
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

@Composable
fun rememberCurrentTime(
	format12: String = "h:mm",
	format24: String = "k:mm",
	updateFrequency: Duration = 1.minutes,
): State<String> {
	val formats = format12 to format24
	return rememberTimeState(updateFrequency, formats) { context, now -> formatCurrentTime(context, format12, format24, now) }
}

/**
 * What [read] makes of the time, anew on every full [updateFrequency] and whenever the time or how the device shows it
 * changes. [key]: what [read] depends on.
 */
@Composable
fun <T> rememberTimeState(updateFrequency: Duration, key: Any?, read: (Context, now: Long) -> T): State<T> {
	val context = LocalContext.current
	val lifecycleOwner = LocalLifecycleOwner.current
	val currentTime = remember(context, key) { mutableStateOf(read(context, System.currentTimeMillis())) }

	LaunchedEffect(currentTime, lifecycleOwner, updateFrequency) {
		// Restarted with the screen, so after standby the time is right at once, as the TextClock of the old screens was
		lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
			// The delay runs on the uptime clock, which stands still while the device sleeps. A time tick, a changed time, time
			// zone or 12/24 hour setting and the screen coming back on end the wait early, like the TextClock listened to them.
			val changed = Channel<Unit>(Channel.CONFLATED)
			val receiver = object : BroadcastReceiver() {
				override fun onReceive(context: Context, intent: Intent) {
					changed.trySend(Unit)
				}
			}
			val filter = IntentFilter().apply {
				addAction(Intent.ACTION_TIME_TICK)
				addAction(Intent.ACTION_TIME_CHANGED)
				addAction(Intent.ACTION_TIMEZONE_CHANGED)
				addAction(Intent.ACTION_SCREEN_ON)
			}
			ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
			try {
				while (true) {
					val now = System.currentTimeMillis()
					currentTime.value = read(context, now)
					withTimeoutOrNull(millisUntilNextChange(now, updateFrequency)) { changed.receive() }
				}
			} finally {
				context.unregisterReceiver(receiver)
			}
		}
	}

	return currentTime
}

// The 12/24 hour setting is read on every update, so a change shows without building the screen again
private fun formatCurrentTime(context: Context, format12: String, format24: String, now: Long): String {
	val format = if (DateFormat.is24HourFormat(context)) format24 else format12
	return DateFormat.format(format, Date(now)).toString()
}

/** Milliseconds from [now] (wall clock) to the next full [updateFrequency], a whole one when [now] lies on it. */
internal fun millisUntilNextChange(now: Long, updateFrequency: Duration): Long {
	val frequency = updateFrequency.inWholeMilliseconds
	return frequency - now.mod(frequency)
}
