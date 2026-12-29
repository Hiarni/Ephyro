package org.jellyfin.androidtv.ui.player.video

import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.BaseScreen
import org.jellyfin.androidtv.ui.livetv.LiveTvRepository
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.navigation.page.Page
import org.jellyfin.androidtv.ui.navigation.page.PageHost
import org.jellyfin.androidtv.ui.playback.OpenVideoPlayers
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.androidtv.ui.playback.VideoQueueStart
import org.jellyfin.androidtv.ui.playback.atStartStream
import org.jellyfin.androidtv.ui.playback.nextup.NextFilmPartFinder
import org.jellyfin.androidtv.ui.playback.rewrite.EndOfItemEvent
import org.jellyfin.androidtv.ui.playback.rewrite.EndOfItemService
import org.jellyfin.androidtv.ui.playback.rewrite.VideoQueueSupplier
import org.jellyfin.androidtv.ui.playback.rewrite.liveTvQueueStart
import org.jellyfin.androidtv.ui.playback.syncCurrentMediaPosition
import org.jellyfin.androidtv.ui.playback.toVideoQueueStart
import org.jellyfin.androidtv.util.coil.releaseImageMemory
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.mediastream.isLiveChannel
import org.jellyfin.playback.core.model.PlaybackOrder
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.core.queue.supplier.QueueSupplier
import org.jellyfin.playback.jellyfin.mediastream.isLiveTvChannel
import org.jellyfin.playback.jellyfin.playbackevent.PlaybackEvent
import org.jellyfin.playback.jellyfin.playbackevent.PlaybackEventService
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.extensions.inWholeTicks
import org.koin.core.component.inject
import timber.log.Timber
import kotlin.time.Duration
import org.jellyfin.androidtv.ui.playback.VideoParts

private val NEXT_FILM_PART_DELAY = 10.seconds

/** Remembers in a new activity that this player ran already. */
class VideoPlayerMemory : ViewModel() {
	var started = false
}

class VideoPlayerPage(host: PageHost, private val startPosition: Duration?) : Page(host) {
	private val videoQueueManager by inject<VideoQueueManager>()
	private val videoParts by inject<VideoParts>()
	private val playbackManager by inject<PlaybackManager>()
	private val api by inject<ApiClient>()
	private val userPreferences by inject<UserPreferences>()
	private val navigationRepository by inject<NavigationRepository>()
	private val openVideoPlayers by inject<OpenVideoPlayers>()
	private val liveTvRepository by inject<LiveTvRepository>()
	private val nextFilmPartFinder by inject<NextFilmPartFinder>()

	private val memory by memory<VideoPlayerMemory>()
	private var leaving = false

	/** What this player put into the queue. Another one there belongs to the player above it. */
	private var ownSupplier: QueueSupplier? = null
	private val ownsQueue get() = playbackManager.queue.getSuppliers().any { it === ownSupplier }

	/** Playing a channel directly failed: this player asks for the next ones to be transcoded right away, like the legacy one. */
	private var liveDirectFailed = false
	private var eventHandler: VideoPlayerEventHandler? = null

	/** The part that follows the last film of the queue in its series, looked up while that plays. */
	private var nextFilmPart: UUID? = null

	override fun onCreate() {
		openVideoPlayers.opened()
		releaseImageMemory()

		// In a new activity the old one has ended playback: [onResume] closes this page like after the home button
		if (memory.started) return
		memory.started = true

		// Create a queue from the items added to the legacy video queue, starting at the chosen item. A live channel gets the other
		// channels around it
		val launched = videoQueueManager.toVideoQueueStart()
		val start = liveTvQueueStart(launched, liveTvRepository.channels.value)
		val tracks = videoQueueManager.trackChoice
		val queueSupplier = VideoQueueSupplier(api, start.items) { index, item ->
			// The start position goes into the request of the chosen item only, so a transcode starts there
			createStreamOptions(item, startTicks = startPosition?.takeIf { index == start.startIndex }?.inWholeTicks)
				.let { options -> tracks?.applyTo(options, item.id) ?: options }
		}

		ownSupplier = queueSupplier

		// Before the queue is filled: an entry can fail right away, and a message nobody collects would leave a black screen. Only
		// while the queue is this one: a player that is still in the back stack must not react to the one above it
		val eventHandler = VideoPlayerEventHandler(
			context = context,
			close = ::closePlayer,
			next = { lifecycleScope.launch { playbackManager.queue.next(usePlaybackOrder = true, useRepeatMode = false) } },
		).also { eventHandler = it }
		lifecycleScope.launch {
			playbackManager.getService<PlaybackEventService>()?.events?.collect { event ->
				if (!ownsQueue) return@collect
				if (event is PlaybackEvent.Retrying && event.liveDirectFailed) onLiveDirectFailed()
				eventHandler.onEvent(event)
			}
		}

		Timber.i("Created a queue with ${queueSupplier.size} items, starting at ${start.startIndex}")

		// Set position once the start entry is in the backend: seeking right away acted on the item that played before. Plain Main
		// (not immediate), so the seek runs after the backend switched to the entry in the step that set its stream, before the
		// first frame. Started before the queue is filled, its first run comes after onCreate, so the cleared queue is not matched.
		startPosition?.let { position ->
			lifecycleScope.launch(Dispatchers.Main) {
				atStartStream(
					currentEntry = playbackManager.queue.entry,
					isStartEntry = {
						playbackManager.queue.entryIndex.value == start.startIndex &&
							playbackManager.queue.getSuppliers().any { it === queueSupplier }
					},
				) { playbackManager.state.seek(position) }
			}
		}

		// Shuffle belongs to music, which sets it for each queue: left on, next would jump to any episode or channel
		playbackManager.state.setPlaybackOrder(PlaybackOrder.DEFAULT)
		playbackManager.queue.clear()
		playbackManager.state.setSpeed(VideoSpeed.selected)
		playbackManager.queue.addSupplier(queueSupplier, start.startIndex)

		// Keep the legacy queue position on the playing entry, as long as the queue is still this one. The channels around a live
		// channel are not part of the legacy queue
		if (start === launched) lifecycleScope.launch {
			playbackManager.queue.entryIndex.collect { index ->
				if (ownsQueue) {
					videoQueueManager.syncCurrentMediaPosition(launched.items, index)
				}
			}
		}

		// Main.immediate runs this right away, so it listens before anything plays
		lifecycleScope.launch {
			playbackManager.getService<EndOfItemService>()?.events?.collect { event -> onEndOfItem(event, launched.items) }
		}

		launched.items.lastOrNull { it.id !in videoParts }?.takeIf { it.type == BaseItemKind.MOVIE && userPreferences[UserPreferences.nextFilmPart] }?.let { film ->
			lifecycleScope.launch {
				// The start of the film goes first
				delay(NEXT_FILM_PART_DELAY)
				nextFilmPart = nextFilmPartFinder.after(film.id).takeIf { part -> launched.items.none { it.id == part } }
			}
		}

		// Stopped from outside, for example with the phone: nothing is left to look at
		lifecycleScope.launch {
			playbackManager.queue.entry.dropWhile { it == null }.collect { entry ->
				// Not right away: the end of an item stops playback too and says after that which screen follows
				if (entry == null) launch(Dispatchers.Main) {
					val stopped = playbackManager.queue.getSuppliers().isEmpty()
					if (stopped && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) closePlayer()
				}
			}
		}

		// Pause player until the initial resume
		playbackManager.state.pause()

		// Opened from a row or the search the channel list may never have been loaded: play the channel, add the others when they are there
		val channel = launched.items.singleOrNull()?.takeIf { it.isLiveTvChannel } ?: return
		if (liveTvRepository.indexOf(channel.id) != -1) return

		lifecycleScope.launch {
			liveTvRepository.loadChannels()
			surroundWithChannels(launched)
		}
	}

	private suspend fun surroundWithChannels(launched: VideoQueueStart) {
		val start = liveTvQueueStart(launched, liveTvRepository.channels.value)
		if (start === launched) return

		val entry = playbackManager.queue.entry.value ?: return
		if (!entry.isLiveChannel || entry.baseItem?.id != launched.items.single().id) return

		val supplier = VideoQueueSupplier(api, start.items) { _, item -> createStreamOptions(item, startTicks = null) }
		if (playbackManager.queue.surroundEntry(entry, supplier, start.startIndex)) ownSupplier = supplier
	}

	/**
	 * Playback stopped after an item ended by itself. The next screen starts the player again at the queue position set here. Only once,
	 * and not after the user already left.
	 */
	private fun onEndOfItem(event: EndOfItemEvent, items: List<BaseItemDto>) {
		if (leaving || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
		leaving = true

		when (event) {
			EndOfItemEvent.Close -> navigationRepository.leave()

			EndOfItemEvent.Finished -> {
				val part = nextFilmPart
				if (part == null) navigationRepository.leave()
				else navigationRepository.navigate(Destinations.nextFilmPart(part), true)
			}

			is EndOfItemEvent.NextUp -> {
				videoQueueManager.syncCurrentMediaPosition(items, event.nextIndex)
				navigationRepository.navigate(Destinations.nextUp(event.nextItemId), true)
			}

			is EndOfItemEvent.StillWatching -> {
				videoQueueManager.syncCurrentMediaPosition(items, event.nextIndex)
				navigationRepository.navigate(Destinations.stillWatching(event.nextItemId), true)
			}
		}
	}

	/**
	 * Stream options from the settings when the entry is created, like the legacy player reads them for each item: transcode
	 * behavior, live TV direct play and burn-in. The bitrate cap stays in the device profile.
	 */
	private fun createStreamOptions(item: BaseItemDto, startTicks: Long?): StreamOptions =
		userPreferences.videoStreamOptions(item, startTicks, liveDirectAllowed = !liveDirectFailed)

	/** For the channels the queue loads from now on, and those it has loaded ahead. */
	private fun onLiveDirectFailed() {
		liveDirectFailed = true
		for (entry in playbackManager.queue.entries.value) entry.streamOptions = entry.streamOptions?.copy(liveDirect = false)
	}

	private fun closePlayer() {
		if (leaving) return
		leaving = true
		navigationRepository.leave()
	}

	@Composable
	override fun Content() {
		BaseScreen {
			VideoPlayerScreen(onClose = ::closePlayer)
		}
	}

	override fun onStart() {

		// Back on the screen after all: it must be possible to leave it
		leaving = false
	}

	override fun onPause() {

		// Another player may already have taken over
		if (ownsQueue) playbackManager.state.pause()
	}

	override fun onResume() {

		// Left with the home button or put to sleep: that ended playback, and the screen below says where to go on
		if (!ownsQueue) lifecycleScope.launch(Dispatchers.Main) { closePlayer() }
		else playbackManager.state.unpause()
	}

	override fun onStop() {

		eventHandler?.dismissDialog()
		// Music plays as it is. A video player that follows sets its own speed after this
		playbackManager.state.setSpeed(1f)
		if (ownsQueue) playbackManager.state.stop()
	}

	override fun onDestroy() {
		openVideoPlayers.closed()
	}
}
