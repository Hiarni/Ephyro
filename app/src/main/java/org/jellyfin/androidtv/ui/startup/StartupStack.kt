package org.jellyfin.androidtv.ui.startup

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** The screens before the home screen. */
sealed interface StartupPage {
	/** The logo, while the session is restored and the home screen opens. */
	data object Splash : StartupPage

	/** The saved servers and those found in the network. */
	data object Servers : StartupPage

	/** Asks for the address of a server. */
	data object AddServer : StartupPage

	/** "Who is watching?" on a server. */
	data class Users(val serverId: UUID) : StartupPage

	/** Signs in to a server, as [username] if it is known. */
	data class Login(val serverId: UUID, val username: String?) : StartupPage

	/** Where to find help with the first connection. */
	data object Help : StartupPage
}

/** A page on the stack. The [id] tells two visits of the same page apart. */
@Immutable
data class StartupEntry(val id: Long, val page: StartupPage)

/** The way through the screens before the home screen. */
class StartupStack {
	private var nextId = 0L
	private val _entries = MutableStateFlow(emptyList<StartupEntry>())

	/** The pages from the first to the one on show; empty until it is known where to start. */
	val entries: StateFlow<List<StartupEntry>> = _entries.asStateFlow()

	val current get() = entries.value.lastOrNull()?.page

	/** Opens [page], Back returns to the one before. */
	fun show(page: StartupPage) {
		if (current != page) _entries.value += entry(page)
	}

	/** Opens [page] instead of the one on show: Back does not return to that one. */
	fun replace(page: StartupPage) {
		_entries.value = entries.value.dropLast(1) + entry(page)
	}

	/** Starts over with [page]. */
	fun reset(page: StartupPage) {
		if (entries.value.singleOrNull()?.page != page) _entries.value = listOf(entry(page))
	}

	/** Whether there was a page to go back to. */
	fun back(): Boolean {
		if (entries.value.size < 2) return false
		_entries.value = entries.value.dropLast(1)
		return true
	}

	private fun entry(page: StartupPage) = StartupEntry(nextId++, page)
}
