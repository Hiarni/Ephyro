package org.jellyfin.androidtv.ui.player.video

import android.os.Bundle
import android.view.LayoutInflater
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
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.androidtv.ui.playback.awaitStartStream
import org.jellyfin.androidtv.ui.playback.rewrite.EndOfItemEvent
import org.jellyfin.androidtv.ui.playback.rewrite.EndOfItemService
import org.jellyfin.androidtv.ui.playback.rewrite.RewriteMediaManager
import org.jellyfin.androidtv.ui.playback.syncCurrentMediaPosition
import org.jellyfin.androidtv.ui.playback.toVideoQueueStart
import org.jellyfin.androidtv.util.coil.releaseImageMemory
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.model.PlaybackOrder
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.core.queue.supplier.QueueSupplier
import org.jellyfin.playback.jellyfin.mediastream.preferredMediaSource
import org.jellyfin.playback.jellyfin.mediastream.videoStreamOptions
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.TranscodePolicy
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.mediaSourceId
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

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		releaseImageMemory()

		// Create a queue from the items added to the legacy video queue, starting at the chosen item
		val start = videoQueueManager.toVideoQueueStart()
		val startPosition = arguments?.getInt(EXTRA_POSITION)?.takeIf { it > 0 }?.milliseconds
		val queueSupplier = StreamOptionsQueueSupplier(RewriteMediaManager.BaseItemQueueSupplier(api, start.items, false)) { index, item ->
			// The start position goes into the request of the chosen item only, so a transcode starts there
			createStreamOptions(item, startTicks = startPosition?.takeIf { index == start.startIndex }?.inWholeTicks)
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

		// Keep the legacy queue position on the playing entry, as long as the queue is still this one
		lifecycleScope.launch {
			playbackManager.queue.entryIndex.collect { index ->
				if (playbackManager.queue.getSuppliers().any { it === queueSupplier }) {
					videoQueueManager.syncCurrentMediaPosition(start.items, index)
				}
			}
		}

		// Main.immediate runs this right away, so it listens before anything plays
		lifecycleScope.launch {
			playbackManager.getService<EndOfItemService>()?.events?.collect { event -> onEndOfItem(event, start.items) }
		}

		// Pause player until the initial resume
		playbackManager.state.pause()
	}

	/**
	 * Playback stopped after an item ended by itself. The next screen starts the player again at the queue position set here. Only once,
	 * and not after the user already left.
	 */
	private fun onEndOfItem(event: EndOfItemEvent, items: List<BaseItemDto>) {
		if (leaving || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
		leaving = true

		when (event) {
			EndOfItemEvent.Close ->
				if (navigationRepository.canGoBack) navigationRepository.goBack()
				else navigationRepository.reset(Destinations.home)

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
	 * behavior, live TV direct play, burn-in and the last chosen audio language. The bitrate cap stays in the device profile.
	 */
	private fun createStreamOptions(item: BaseItemDto, startTicks: Long?): StreamOptions = videoStreamOptions(
		item = item,
		startTicks = startTicks,
		transcodePolicy = when (userPreferences[UserPreferences.transcodeBehavior]) {
			TranscodeBehavior.AUTO -> TranscodePolicy.AUTO
			TranscodeBehavior.NEVER -> TranscodePolicy.NEVER
			TranscodeBehavior.ALWAYS -> TranscodePolicy.ALWAYS
		},
		liveDirect = userPreferences[UserPreferences.liveTvDirectPlayEnabled],
		burnInSubtitles = userPreferences[UserPreferences.subtitlesBurnDuringTranscode],
		audioLanguage = videoQueueManager.getLastPlayedAudioLanguageIsoCode(),
	)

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

		playbackManager.state.stop()
	}
}

/**
 * Gives every entry of [supplier] its stream options and media source (the one with the item's own id, like the legacy player),
 * when the queue loads it.
 */
private class StreamOptionsQueueSupplier(
	private val supplier: QueueSupplier,
	private val optionsFor: (index: Int, item: BaseItemDto) -> StreamOptions,
) : QueueSupplier {
	override val size: Int get() = supplier.size

	override suspend fun getItem(index: Int): QueueEntry? = supplier.getItem(index)?.also { entry ->
		val item = entry.baseItem ?: return@also
		entry.streamOptions = optionsFor(index, item)
		entry.mediaSourceId = item.preferredMediaSource()?.id
	}
}
