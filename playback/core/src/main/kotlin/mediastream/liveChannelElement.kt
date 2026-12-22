package org.jellyfin.playback.core.mediastream

import org.jellyfin.playback.core.element.ElementKey
import org.jellyfin.playback.core.element.requiredElement
import org.jellyfin.playback.core.queue.QueueEntry

private val liveChannelKey = ElementKey<Boolean>("LiveChannel")

/**
 * Whether this [QueueEntry] is a live TV channel in a queue of channels. Moving through such a queue means changing the channel, so
 * the player never does it by itself: nothing is preloaded while the channel plays and a channel that fails does not skip to the
 * next one.
 */
var QueueEntry.isLiveChannel by requiredElement(liveChannelKey) { false }
