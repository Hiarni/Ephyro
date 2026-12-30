package org.jellyfin.playback.jellyfin.playsession

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import timber.log.Timber
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** About two minutes: later the title may have been watched further elsewhere, and the old position would replace that. */
private val PAUSES = listOf(2, 5, 10, 20, 30, 60).map { it.seconds }

private const val FIRST_SERVER_ERROR = 500

/** Whether asking again may help: not when the server understood and refused. */
fun Throwable.mayPass(): Boolean = this !is CancellationException && (this as? InvalidStatusException)?.let { it.status >= FIRST_SERVER_ERROR } != false

/**
 * Tells the server again where a title was stopped, when it could not be reached at that moment: the title would stay in
 * "Continue watching" otherwise. A new start of the same title makes the old stop void.
 */
class LostStops(private val scope: CoroutineScope, private val pauses: List<Duration> = PAUSES) {
	/** Per account, by its access, and title. */
	private val waiting = HashMap<Pair<String?, UUID>, Job>()

	/** Repeats [tell] for the title [item] of [account] until it is through, or fails in a way that stays. */
	fun retry(account: String?, item: UUID, tell: suspend () -> Unit) = synchronized(waiting) {
		waiting.remove(account to item)?.cancel()
		waiting[account to item] = scope.launch {
			for (pause in pauses) {
				delay(pause)
				val error = runCatching { tell() }.exceptionOrNull() ?: return@launch
				if (error is CancellationException) throw error
				Timber.w(error, "The end of a playback could not be reported again")
				if (!error.mayPass()) return@launch
			}
		}
	}

	/** The title [item] starts again, for the same [account]. */
	fun forget(account: String?, item: UUID) = synchronized(waiting) { waiting.remove(account to item)?.cancel() }
}
