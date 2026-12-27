package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.util.StoredOrder
import org.jellyfin.sdk.model.api.BaseItemDto
import java.util.UUID

/** A button in the middle of the main toolbar. */
@Immutable
sealed interface ToolbarEntry {
	/** Name in the stored order. */
	val key: String

	data object Home : ToolbarEntry {
		override val key = "home"
	}

	data class Library(val item: BaseItemDto) : ToolbarEntry {
		override val key = libraryKey(item.id)
	}

	data object Favorites : ToolbarEntry {
		override val key = "favorites"
	}

	data object Watchlist : ToolbarEntry {
		override val key = "watchlist"
	}

	data object Search : ToolbarEntry {
		override val key = "search"
	}

	companion object {
		fun libraryKey(id: UUID): String = id.toString()

		/** All entries in their default order. */
		fun all(libraries: Collection<BaseItemDto>): List<ToolbarEntry> = buildList {
			add(Home)
			libraries.distinctBy { it.id }.mapTo(this, ::Library)
			add(Favorites)
			add(Watchlist)
			add(Search)
		}
	}
}

/** Order and visibility of the toolbar's buttons as the user set them. */
@Immutable
data class ToolbarChoice(val order: List<String> = emptyList(), val hidden: Set<String> = emptySet()) {
	/** Every entry in the user's order, hidden ones as well. */
	fun ordered(libraries: Collection<BaseItemDto>): List<ToolbarEntry> =
		StoredOrder.apply(ToolbarEntry.all(libraries), order, ToolbarEntry::key)

	/** The buttons to show. The one of the open screen ([active]) always does, the focus goes there. */
	fun shown(libraries: Collection<BaseItemDto>, active: ToolbarEntry?): List<ToolbarEntry> =
		ordered(libraries).filter { it == active || !isHidden(it) }

	/** "Home" stays: it is the way back from everywhere. */
	fun isHidden(entry: ToolbarEntry): Boolean = entry != ToolbarEntry.Home && entry.key in hidden
}

/** The [ToolbarChoice] of the preferences, shared as state so an open toolbar follows a change at once. Main thread only. */
@Stable
class ToolbarSettings(private val userPreferences: UserPreferences) {
	private val state = mutableStateOf(
		ToolbarChoice(
			order = StoredOrder.parse(userPreferences[UserPreferences.toolbarOrder]),
			hidden = StoredOrder.parse(userPreferences[UserPreferences.toolbarHidden]).toSet(),
		)
	)

	val choice: State<ToolbarChoice> get() = state

	fun move(libraries: Collection<BaseItemDto>, entry: ToolbarEntry, by: Int) {
		val current = state.value
		val order = StoredOrder.move(current.ordered(libraries).map { it.key }, current.order, entry.key, by)
		userPreferences[UserPreferences.toolbarOrder] = StoredOrder.serialize(order)
		state.value = current.copy(order = order)
	}

	fun setHidden(entry: ToolbarEntry, hidden: Boolean) {
		val current = state.value
		val keys = if (hidden) current.hidden + entry.key else current.hidden - entry.key
		userPreferences[UserPreferences.toolbarHidden] = StoredOrder.serialize(keys.sorted())
		state.value = current.copy(hidden = keys)
	}
}
