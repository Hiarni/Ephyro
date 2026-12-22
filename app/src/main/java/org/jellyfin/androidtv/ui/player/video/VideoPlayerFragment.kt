package org.jellyfin.androidtv.ui.player.video

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.TranscodeBehavior
import org.jellyfin.androidtv.ui.base.BaseScreen
import org.jellyfin.androidtv.ui.livetv.TvManager
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.androidtv.ui.playback.VideoQueueStart
import org.jellyfin.androidtv.ui.playback.awaitStartStream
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
import org.jellyfin.playback.jellyfin.mediastream.videoStreamOptions
import org.jellyfin.playback.jellyfin.playbackevent.PlaybackEvent
import org.jellyfin.playback.jellyfin.playbackevent.PlaybackEventService
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.TranscodePolicy
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.extensions.inWholeTicks
import org.koin.android.ext.android.inject
import timber.log.Timber
import kotlin.time.Duration.Companion.milliseconds

class VideoPlayerFragment : Fragment() {
	companion object {
		const val EXTRA_POSITION: String = "position"
	}

	private val videoQueueManager by inject<VideoQueueManager>()
	private val playbackManager by inject<PlaybackManager>()
	private val api by inject<ApiClient>()
	private val userPreferences by inject<UserPreferences>()
	private val navigationRepository by inject<NavigationRepository>()

	private var leaving = false

	/** What this player put into the queue. Another one there belongs to the player above it. */
	private var ownSupplier: QueueSupplier? = null
	private val ownsQueue get() = playbackManager.queue.getSuppliers().any { it === ownSupplier }

	/** Playing a channel directly failed: this player asks for the next ones to be transcoded right away, like the legacy one. */
	private var liveDirectFailed = false
	private var eventHandler: VideoPlayerEventHandler? = null

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		releaseImageMemory()

		// Create a queue from the items added to the legacy video queue, starting at the chosen item. A live channel gets the other
		// channels around it
		val launched = videoQueueManager.toVideoQueueStart()
		val start = liveTvQueueStart(launched, TvManager.getAllChannels())
		val startPosition = arguments?.getInt(EXTRA_POSITION)?.takeIf { it > 0 }?.milliseconds
		val queueSupplier = VideoQueueSupplier(api, start.items) { index, item ->
			// The start position goes into the request of the chosen item only, so a transcode starts there
			createStreamOptions(item, startTicks = startPosition?.takeIf { index == start.startIndex }?.inWholeTicks)
		}

		ownSupplier = queueSupplier

		// Before the queue is filled: an entry can fail right away, and a message nobody collects would leave a black screen. Only
		// while the queue is this one: a player that is still in the back stack must not react to the one above it
		val eventHandler = VideoPlayerEventHandler(
			context = requireContext(),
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
				awaitStartStream(playbackManager.queue.entry) {
					playbackManager.queue.entryIndex.value == start.startIndex &&
						playbackManager.queue.getSuppliers().any { it === queueSupplier }
				}
				playbackManager.state.seek(position)
			}
		}

		// Shuffle belongs to music, which sets it for each queue: left on, next would jump to any episode or channel
		playbackManager.state.setPlaybackOrder(PlaybackOrder.DEFAULT)
		playbackManager.queue.clear()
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

		// Pause player until the initial resume
		playbackManager.state.pause()
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)

		// Opened from a row or the search the channel list may never have been loaded: play the channel, add the others when they are there
		val launched = videoQueueManager.toVideoQueueStart()
		val channel = launched.items.singleOrNull()?.takeIf { it.isLiveTvChannel } ?: return
		if (TvManager.getAllChannelsIndex(channel.id) != -1) return

		TvManager.loadAllChannels(this) {
			viewLifecycleOwner.lifecycleScope.launch { surroundWithChannels(launched) }
			null
		}
	}

	private suspend fun surroundWithChannels(launched: VideoQueueStart) {
		val start = liveTvQueueStart(launched, TvManager.getAllChannels())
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
			EndOfItemEvent.Close -> goBack()

			is EndOfItemEvent.NextUp -> {
				videoQueueManager.syncCurrentMediaPosition(items, event.nextIndex)
				navigationRepository.navigate(Destinations.nextUp(event.nextItemId, newPlayer = true), true)
			}

			is EndOfItemEvent.StillWatching -> {
				videoQueueManager.syncCurrentMediaPosition(items, event.nextIndex)
				navigationRepository.navigate(Destinations.stillWatching(event.nextItemId, newPlayer = true), true)
			}
		}
	}

	/**
	 * Stream options from the settings when the entry is created, like the legacy player reads them for each item: transcode
	 * behavior, live TV direct play and burn-in. The bitrate cap stays in the device profile.
	 */
	private fun createStreamOptions(item: BaseItemDto, startTicks: Long?): StreamOptions = videoStreamOptions(
		item = item,
		startTicks = startTicks,
		transcodePolicy = when (userPreferences[UserPreferences.transcodeBehavior]) {
			TranscodeBehavior.AUTO -> TranscodePolicy.AUTO
			TranscodeBehavior.NEVER -> TranscodePolicy.NEVER
			TranscodeBehavior.ALWAYS -> TranscodePolicy.ALWAYS
		},
		liveDirect = userPreferences[UserPreferences.liveTvDirectPlayEnabled] && !liveDirectFailed,
		burnInSubtitles = userPreferences[UserPreferences.subtitlesBurnDuringTranscode],
	)

	/** For the channels the queue loads from now on, and those it has loaded ahead. */
	private fun onLiveDirectFailed() {
		liveDirectFailed = true
		for (entry in playbackManager.queue.entries.value) entry.streamOptions = entry.streamOptions?.copy(liveDirect = false)
	}

	private fun closePlayer() {
		if (leaving) return
		leaving = true
		goBack()
	}

	/** Leave the player like the legacy one, to the screen below or home when there is none (started from outside the app). */
	private fun goBack() {
		if (navigationRepository.canGoBack) navigationRepository.goBack()
		else navigationRepository.reset(Destinations.home)
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	) = content {
		BaseScreen {
			VideoPlayerScreen()
		}
	}

	override fun onPause() {
		super.onPause()

		playbackManager.state.pause()
	}

	override fun onResume() {
		super.onResume()

		playbackManager.state.unpause()
	}

	override fun onStop() {
		super.onStop()

		eventHandler?.dismissDialog()
		playbackManager.state.stop()
	}
}
