@file:JvmName("CoroutineUtils")

package org.jellyfin.androidtv.util

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.jellyfin.androidtv.constant.CustomMessage
import org.jellyfin.androidtv.data.repository.CustomMessageEvent
import org.jellyfin.androidtv.data.repository.CustomMessageRepository

/**
 * The messages pushed after this call, each once, while [lifecycle] is resumed; a push that came while it was paused
 * follows when it resumes. Register once per lifecycle (in onCreate), every registration is a listener of its own.
 */
fun CustomMessageRepository.newMessages(lifecycle: Lifecycle): Flow<CustomMessage> =
	message
		.flowWithLifecycle(lifecycle, Lifecycle.State.RESUMED)
		.unhandledSince(message.value)

/**
 * Drops [handled] and every event already passed on. The repository keeps its last event and replays it on every
 * resume; handled twice, it would refresh the cards of an old change again each time the screen comes back.
 */
internal fun Flow<CustomMessageEvent?>.unhandledSince(handled: CustomMessageEvent?): Flow<CustomMessage> = flow {
	var last = handled
	collect { event ->
		if (event == null || event === last) return@collect
		last = event
		emit(event.message)
	}
}
