package org.jellyfin.androidtv.data.repository

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.jellyfin.androidtv.constant.CustomMessage

/**
 * One push of a [message]. Every push is a new instance (identity equality), so a listener can tell a message pushed
 * twice from the same push replayed to it when it resumes.
 */
class CustomMessageEvent(val message: CustomMessage)

interface CustomMessageRepository {
	/** The last push; it stays here so a screen that was paused meanwhile still gets it when it resumes. */
	val message: StateFlow<CustomMessageEvent?>
	fun pushMessage(message: CustomMessage)
}

class CustomMessageRepositoryImpl : CustomMessageRepository {
	private val _message = MutableStateFlow<CustomMessageEvent?>(null)
	override val message get() = _message.asStateFlow()

	override fun pushMessage(message: CustomMessage) {
		_message.value = CustomMessageEvent(message)
	}
}
