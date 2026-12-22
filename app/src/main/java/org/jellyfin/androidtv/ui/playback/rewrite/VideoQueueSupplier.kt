package org.jellyfin.androidtv.ui.playback.rewrite

import org.jellyfin.androidtv.ui.playback.VideoQueueStart
import org.jellyfin.playback.core.mediastream.isLiveChannel
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.core.queue.supplier.QueueSupplier
import org.jellyfin.playback.jellyfin.mediastream.isLiveTvChannel
import org.jellyfin.playback.jellyfin.mediastream.preferredMediaSource
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.mediaSourceId
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto

/**
 * The queue of the new video player. Every entry gets its stream options and media source (the one with the item's own id, like the
 * legacy player) when the queue loads it, and live channels are marked as such.
 */
class VideoQueueSupplier(
	api: ApiClient,
	val items: List<BaseItemDto>,
	private val optionsFor: (index: Int, item: BaseItemDto) -> StreamOptions,
) : QueueSupplier {
	private val supplier = RewriteMediaManager.BaseItemQueueSupplier(api, items, false)

	override val size: Int get() = items.size

	override suspend fun getItem(index: Int): QueueEntry? = supplier.getItem(index)?.also { entry ->
		val item = items[index]
		entry.streamOptions = optionsFor(index, item)
		entry.mediaSourceId = item.preferredMediaSource()?.id
		entry.isLiveChannel = item.isLiveTvChannel
	}
}

/**
 * A single live channel brings all [channels] along, in their order, so next and previous change the channel. The channel keeps its
 * launched item, which carries the program data. Anything else, and a channel that is not (yet) in [channels], starts as launched.
 *
 * There is no wrap-around: like next and previous in the legacy player nothing happens at either end.
 */
fun liveTvQueueStart(start: VideoQueueStart, channels: List<BaseItemDto>): VideoQueueStart {
	val channel = start.items.singleOrNull()?.takeIf { it.isLiveTvChannel } ?: return start
	val index = channels.indexOfFirst { it.id == channel.id }
	if (index == -1) return start

	return VideoQueueStart(
		items = channels.mapIndexed { i, item -> if (i == index) channel else item },
		startIndex = index,
	)
}
