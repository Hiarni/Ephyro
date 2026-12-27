package org.jellyfin.androidtv.ui.tv.music

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import org.jellyfin.playback.core.queue.QueueEntry
import java.util.IdentityHashMap
import java.util.WeakHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.ui.itemhandling.AudioQueueBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.tv.library.LibraryItemLoader
import org.jellyfin.androidtv.ui.tv.rows.ItemRow
import org.jellyfin.androidtv.ui.tv.rows.RowEntry
import org.jellyfin.androidtv.ui.tv.rows.RowSelector
import org.jellyfin.androidtv.ui.tv.rows.buildRowEntries
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.sdk.model.api.BaseItemDto
import timber.log.Timber
import java.util.UUID
import kotlin.coroutines.CoroutineContext

const val QUEUE_ROW = "queue"

/** Starting other music empties the queue for a moment: the page only leaves when nothing follows. */
const val NOW_PLAYING_LEAVE_DELAY_MS = 500L

/** The music that plays (or is paused), everything but the time. */
@Immutable
data class NowPlayingState(
	val item: BaseItemDto,
	val position: String,
	val size: String,
	val playing: Boolean,
	val repeat: Boolean,
	val shuffle: Boolean,
	val hasPrevious: Boolean,
	val hasNext: Boolean,
	val canShuffle: Boolean,
) {
	val artist: String get() = item.artists?.firstOrNull() ?: item.albumArtist.orEmpty()
	val genres: String get() = item.genres.orEmpty().joinToString(" / ")

	/** What the buttons can do now, in their order on the page. */
	val enabled: List<NowPlayingAction>
		get() = NowPlayingAction.entries.filter { action ->
			when (action) {
				NowPlayingAction.PREVIOUS -> hasPrevious
				NowPlayingAction.NEXT -> hasNext
				NowPlayingAction.SHUFFLE -> canShuffle
				NowPlayingAction.ALBUM -> item.albumId != null
				NowPlayingAction.ARTIST -> !item.albumArtists.isNullOrEmpty()
				else -> true
			}
		}

	companion object {
		/** Null while no music is in the queue. */
		fun of(mediaManager: MediaManager): NowPlayingState? = mediaManager.currentAudioItem?.let { item ->
			NowPlayingState(
				item = item,
				position = mediaManager.currentAudioQueueDisplayPosition.orEmpty(),
				size = mediaManager.currentAudioQueueDisplaySize.orEmpty(),
				playing = mediaManager.isPlayingAudio,
				repeat = mediaManager.isRepeatMode,
				shuffle = mediaManager.isShuffleMode,
				hasPrevious = mediaManager.hasPrevAudioItem(),
				hasNext = mediaManager.hasNextAudioItem(),
				canShuffle = mediaManager.currentAudioQueueSize > 1,
			)
		}
	}
}

/** Emits whenever something of [NowPlayingState] may have changed. */
fun nowPlayingChanges(playbackManager: PlaybackManager): Flow<Unit> = combine(
	playbackManager.queue.entry,
	playbackManager.queue.entries,
	playbackManager.queue.entryIndex,
	playbackManager.state.playState,
	combine(playbackManager.state.repeatMode, playbackManager.state.playbackOrder, playbackManager.queue.additions) { _, _, _ -> },
) { _ -> }

/** Builds the card of a track of the queue. */
fun interface QueueCardFactory {
	fun card(track: BaseRowItem, key: String): RowEntry
}

/** The page "Now playing" of the music player. */
@OptIn(ExperimentalCoroutinesApi::class)
class NowPlayingViewModel(
	mediaManager: MediaManager,
	changes: Flow<Unit>,
	/** The queue from the current track on. */
	private val tracks: Flow<List<BaseRowItem>>,
	private val itemLoader: LibraryItemLoader,
	private val workContext: CoroutineContext = Dispatchers.Default,
) : ViewModel() {
	val state: StateFlow<NowPlayingState?> = changes.map { NowPlayingState.of(mediaManager) }
		.stateIn(viewModelScope, SharingStarted.Eagerly, NowPlayingState.of(mediaManager))

	/** The music is over: nothing left to show. */
	val ended: Flow<Unit> = state.transformLatest { state ->
		if (state != null) return@transformLatest
		delay(NOW_PLAYING_LEAVE_DELAY_MS)
		emit(Unit)
	}

	private val factory = MutableStateFlow<QueueCardFactory?>(null)

	/** Counts the changes of items that are already in the queue. */
	private val itemChanges = MutableStateFlow(0)
	private var shown: List<BaseRowItem> = emptyList()

	/** Tells a track that is in the queue twice apart, also when it moves up. */
	private val numbers = WeakHashMap<QueueEntry, Int>()

	/** The current track and the ones after it. */
	val queue: StateFlow<ItemRow?> = combine(tracks, factory.filterNotNull(), itemChanges) { tracks, factory, _ -> tracks to factory }
		.mapLatest { (tracks, factory) ->
			val current = tracks.map(::current)
			shown = current
			if (current.isEmpty()) return@mapLatest null
			val keys = current.associateWithTo(IdentityHashMap(), ::keyOf)
			ItemRow(
				key = QUEUE_ROW,
				title = null,
				entries = withContext(workContext) {
					buildRowEntries(
						items = current,
						previous = emptyList(),
						id = keys::getValue,
						unchanged = { _, _ -> false },
						create = factory::card,
					)
				},
			)
		}
		.stateIn(viewModelScope, SharingStarted.Eagerly, null)

	val selector = RowSelector(viewModelScope, queue.map(::listOfNotNull))

	fun setFactory(factory: QueueCardFactory) {
		this.factory.value = factory
	}

	private fun keyOf(track: BaseRowItem): String {
		if (track !is AudioQueueBaseRowItem) return track.itemId.toString()
		return "${track.itemId}:${numbers.getOrPut(track.queueEntry) { numbers.size }}"
	}

	/** The row item with what the entry of the queue holds now. */
	private fun current(track: BaseRowItem): BaseRowItem {
		if (track !is AudioQueueBaseRowItem || track.queueEntry.baseItem === track.baseItem) return track
		return AudioQueueBaseRowItem(track.queueEntry)
	}

	/** Favorite was set from the menu of a track: the entries keep their item, so the menu would offer it again. */
	fun onItemChanged(id: UUID) {
		val entries = shown.filterIsInstance<AudioQueueBaseRowItem>().map { it.queueEntry }.filter { it.baseItem?.id == id }
		if (entries.isEmpty()) return
		viewModelScope.launch {
			@Suppress("TooGenericExceptionCaught")
			val userData = try {
				itemLoader.load(id).userData
			} catch (error: CancellationException) {
				throw error
			} catch (error: Exception) {
				Timber.w(error, "Unable to refresh a track of the queue")
				return@launch
			}
			for (entry in entries) entry.baseItem = entry.baseItem?.copy(userData = userData)
			itemChanges.value++
		}
	}
}
