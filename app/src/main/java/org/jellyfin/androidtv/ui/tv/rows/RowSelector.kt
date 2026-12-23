package org.jellyfin.androidtv.ui.tv.rows

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn

/** The header and the backdrop follow the focus once it rests this long, not every card a held key passes. */
const val SELECTION_SETTLE_MS = 120L

/** What the header and the backdrop show: the card the focus rests on, null for something that is no item. */
class RowSelection(val entry: RowEntry?, val backdropKey: String?) {
	override fun equals(other: Any?) = other is RowSelection && other.entry === entry && other.backdropKey == backdropKey
	override fun hashCode() = System.identityHashCode(entry) * 31 + backdropKey.hashCode()

	companion object {
		val None = RowSelection(null, null)
	}
}

/** Follows the focus in the [rows] of a screen. */
@OptIn(FlowPreview::class)
class RowSelector(scope: CoroutineScope, rows: Flow<List<TvColumnRow>>) {
	class Focus(val rowKey: String, val key: String?)

	private val _focus = MutableStateFlow<Focus?>(null)
	val focus: Focus? get() = _focus.value

	/** Every step of the focus, at once. */
	val focusChanges: StateFlow<Focus?> get() = _focus

	/**
	 * The card with the focus as its row shows it now, so a refreshed item also refreshes the header; null until a card
	 * had the focus.
	 */
	val selection: StateFlow<RowSelection?> = combine(_focus, rows) { focus, rows ->
		if (focus == null) return@combine null
		if (focus.key == null) return@combine RowSelection.None
		RowSelection(
			entry = rows.findEntry(focus.rowKey, focus.key),
			backdropKey = (rows.firstOrNull { it.key == focus.rowKey } as? ItemRow)?.backdropKey,
		)
	}
		.distinctUntilChanged()
		.debounce(SELECTION_SETTLE_MS)
		.stateIn(scope, SharingStarted.Eagerly, null)

	/** A card got the focus; [key] null: something in the row [rowKey] that is no item (a notification). */
	fun onFocused(rowKey: String, key: String?) {
		_focus.value = Focus(rowKey, key)
	}
}
