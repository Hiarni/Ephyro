package org.jellyfin.androidtv.ui

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.playback.PlaybackControllerContainer
import org.jellyfin.androidtv.ui.playback.rewrite.isMusicPath
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.backend.PlayerBackendEvent
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * Tracks user interaction for the in-app screensaver and watched episodes for "still watching". The legacy player reports start and
 * end itself; with [playbackManager] the new player's start, end and duration are read from its state.
 */
class InteractionTrackerViewModel(
	private val userPreferences: UserPreferences,
	private val playbackControllerContainer: PlaybackControllerContainer,
	private val playbackManager: PlaybackManager? = null,
) : ViewModel() {
	// Screensaver

	private var timer: Job? = null
	private var locks = 0

	// Still Watching

	private var isWatchingEpisodes = false
	private var episodeCount = 0
	private var watchTime = 0L
	private var episodeWasInterrupted: Boolean = false

	// Preferences

	private val inAppEnabled get() = userPreferences[UserPreferences.screensaverInAppEnabled]
	private val timeout get() = userPreferences[UserPreferences.screensaverInAppTimeout].milliseconds
	private val stillWatchingBehavior get() = userPreferences[UserPreferences.stillWatchingBehavior]

	// State

	private val _screensaverVisible = MutableStateFlow(false)
	val visible get() = _screensaverVisible.asStateFlow()

	private val _keepScreenOn = MutableStateFlow(inAppEnabled)
	val keepScreenOn get() = _keepScreenOn.asStateFlow()

	var activityPaused: Boolean = false
		set(value) {
			field = value
			notifyInteraction(canCancel = true, userInitiated = false)
		}

	init {
		notifyInteraction(canCancel = true, userInitiated = false)
		playbackManager?.let(::trackNewPlayer)
	}

	fun getShowStillWatching(): Boolean = isStillWatchingDue(episodeCount, watchTime.milliseconds)

	/** What [getShowStillWatching] is going to say once the item that plays now, [duration] long, ended on its own. */
	fun getShowStillWatchingAfter(duration: Duration): Boolean =
		isStillWatchingDue(if (episodeWasInterrupted) episodeCount else episodeCount + 1, watchTime.milliseconds + duration)

	private fun isStillWatchingDue(episodeCount: Int, watchTime: Duration): Boolean {
		if (!stillWatchingBehavior.enabled) return false

		if (stillWatchingBehavior.episodeCount > 0 && episodeCount >= stillWatchingBehavior.episodeCount) return true
		if (stillWatchingBehavior.minDuration > Duration.ZERO && watchTime >= stillWatchingBehavior.minDuration) return true

		return false
	}

	fun notifyStartSession(item: BaseItemDto, items: List<BaseItemDto>) {
		// No need to track when only watching 1 episode
		if (item.type == BaseItemKind.EPISODE && items.size > 1) {
			resetSession()
			episodeWasInterrupted = false
		}
	}

	fun notifyStillWatching() {
		resetSession()
	}

	fun onEpisodeWatched() = countWatched(playbackControllerContainer.playbackController?.duration ?: 0)

	private fun countWatched(durationMs: Long) {
		if (!episodeWasInterrupted) episodeCount++
		watchTime += durationMs
		episodeWasInterrupted = false
	}

	/**
	 * The new player reports nothing itself: count its videos when they start playing and when they end on their own, like the
	 * legacy player does when prepared and on completion. This view model is a singleton that activities also put in their store,
	 * so finishing one clears [viewModelScope] while the tracker lives on: collect in a scope that lives as long as the tracker.
	 * The music path is not counted (see [org.jellyfin.androidtv.ui.playback.rewrite.isMusicPath]): a video a mixed music list
	 * brought along was never counted before either.
	 */
	private fun trackNewPlayer(manager: PlaybackManager) {
		var startedEntry: QueueEntry? = null

		manager.state.backendEvents
			.onEach { event ->
				when (event) {
					is PlayerBackendEvent.PlayStateChanged -> {
						val entry = event.stream?.queueEntry
						if (event.state == PlayState.PLAYING && entry != null && entry !== startedEntry) {
							startedEntry = entry
							if (!isMusicPath(entry)) entry.baseItem?.let(::notifyStart)
						}
					}

					is PlayerBackendEvent.MediaStreamEnded -> {
						if (startedEntry === event.stream.queueEntry) startedEntry = null
						val entry = event.stream.queueEntry
						if (entry.baseItem?.mediaType != MediaType.VIDEO || isMusicPath(entry)) return@onEach

						// The stream ended on its own, so its end position is its duration; the player may already be on the next item
						countWatched(event.position.inWholeMilliseconds)
					}

					else -> Unit
				}
			}
			.launchIn(CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
	}

	fun notifyStart(item: BaseItemDto) {
		if (item.type == BaseItemKind.EPISODE) isWatchingEpisodes = true
	}

	fun notifyInteraction(canCancel: Boolean, userInitiated: Boolean) {
		// Cancel pending screensaver timer (if any)
		timer?.cancel()

		// If watching episodes, reset episode count and watch time
		if (isWatchingEpisodes && userInitiated) {
			resetSession()
			episodeWasInterrupted = true
		}

		// Hide screensaver when interacted with allowed cancellation or when disabled
		if (_screensaverVisible.value && (canCancel || !inAppEnabled || activityPaused)) {
			_screensaverVisible.value = false
		}

		// Create new timer to show screensaver when enabled
		if (inAppEnabled && !activityPaused && locks == 0) {
			timer = viewModelScope.launch {
				delay(timeout)
				_screensaverVisible.value = true
			}
		}

		// Update KEEP_SCREEN_ON flag value
		_keepScreenOn.value = inAppEnabled || locks > 0
	}

	/**
	 * Create a lock that prevents the screensaver for running until the returned function is called
	 * or the lifecycle is destroyed.
	 *
	 * @return Function to cancel the lock
	 */
	fun addLifecycleLock(lifecycle: Lifecycle): () -> Unit {
		if (lifecycle.currentState == Lifecycle.State.DESTROYED) return {}

		val lock = ScreensaverLock(lifecycle)
		lock.activate()
		return lock::cancel
	}

	private inner class ScreensaverLock(private val lifecycle: Lifecycle) : LifecycleEventObserver {
		private var active: Boolean = false

		override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
			if (event == Lifecycle.Event.ON_DESTROY) cancel()
		}

		fun activate() {
			if (active) return
			lifecycle.addObserver(this)
			locks++
			notifyInteraction(canCancel = true, userInitiated = false)
			active = true
		}

		fun cancel() {
			if (!active) return
			locks--
			lifecycle.removeObserver(this)
			notifyInteraction(canCancel = false, userInitiated = false)
			active = false
		}
	}

	private fun resetSession() {
		watchTime = 0L
		episodeCount = 0
	}
}
