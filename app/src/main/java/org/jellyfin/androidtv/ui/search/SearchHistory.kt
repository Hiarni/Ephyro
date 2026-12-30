package org.jellyfin.androidtv.ui.search

import android.content.SharedPreferences
import androidx.core.content.edit

/** What an account searched for last, newest first. Only on this device. [owner] is null while nobody is signed in. */
class SearchHistory(
	private val preferences: SharedPreferences,
	private val owner: () -> String?,
) {
	fun read(): List<String> = owner()
		?.let { preferences.getString(it, null) }
		?.split(SEPARATOR)
		?.filter { it.isNotBlank() }
		.orEmpty()

	fun add(query: String) {
		val owner = owner() ?: return
		// A text field of one line, but voice search may send anything
		val text = query.trim().replace(SEPARATOR, " ")
		if (text.isEmpty()) return
		val searches = listOf(text) + read().filterNot { it.equals(text, ignoreCase = true) }
		preferences.edit { putString(owner, searches.take(LIMIT).joinToString(SEPARATOR)) }
	}

	fun clear() {
		val owner = owner() ?: return
		preferences.edit { remove(owner) }
	}

	companion object {
		const val NAME = "search_history"
		private const val LIMIT = 8
		private const val SEPARATOR = "\n"
	}
}
